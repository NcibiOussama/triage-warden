package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/** Tests the scan API through real HTTP calls, as the console uses it. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ScanApiTests {

	private static final String BOUNDARY = "----triagewarden-test-boundary";

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private ScanRepository scans;

	@Autowired
	private FindingRepository findings;

	private final HttpClient http = HttpClient.newHttpClient();

	@BeforeEach
	void emptyTheTables() {
		scans.deleteAll();
	}

	@Test
	void importsAReportAndCountsBySeverity() throws Exception {
		HttpResponse<String> created = upload("semgrep.sarif", sample());

		assertThat(created.statusCode()).isEqualTo(201);
		assertThat(created.body()).contains("\"name\":\"semgrep.sarif\"", "\"tool\":\"Semgrep OSS\"", "\"critical\":1",
				"\"high\":1", "\"medium\":2", "\"low\":1", "\"total\":5");
		assertThat(findings.count()).isEqualTo(5);
	}

	@Test
	void listsTheFindingsWithTheMostSeriousFirst() throws Exception {
		String id = id(upload("semgrep.sarif", sample()));

		String body = get("/" + id + "/findings").body();

		assertThat(body).contains("\"total\":5");
		assertThat(body.indexOf("\"severity\":\"CRITICAL\"")).isLessThan(body.indexOf("\"severity\":\"HIGH\""));
		assertThat(body.indexOf("\"severity\":\"HIGH\"")).isLessThan(body.indexOf("\"severity\":\"MEDIUM\""));
		assertThat(body.indexOf("\"severity\":\"MEDIUM\"")).isLessThan(body.indexOf("\"severity\":\"LOW\""));
		assertThat(body).contains("\"filePath\":\"src/main/java/com/example/UserRepository.java\"",
				"\"startLine\":88");
	}

	@Test
	void givesTheFindingsPageByPage() throws Exception {
		String id = id(upload("semgrep.sarif", sample()));

		String first = get("/" + id + "/findings?page=0&size=2").body();
		String last = get("/" + id + "/findings?page=2&size=2").body();

		assertThat(count(first, "\"ruleId\"")).isEqualTo(2);
		assertThat(count(last, "\"ruleId\"")).isEqualTo(1);
		assertThat(first).contains("\"total\":5", "\"page\":0", "\"size\":2");
	}

	@Test
	void limitsThePageSize() throws Exception {
		String id = id(upload("semgrep.sarif", sample()));

		assertThat(get("/" + id + "/findings?size=100000").body()).contains("\"size\":200");
		assertThat(get("/" + id + "/findings?page=-5&size=0").body()).contains("\"page\":0", "\"size\":1");
	}

	@Test
	void keepsOnlyTheLastPartOfAFileName() throws Exception {
		HttpResponse<String> created = upload("..\\\\..\\\\secret/../report.sarif", sample());

		assertThat(created.body()).contains("\"name\":\"report.sarif\"");
	}

	@Test
	void refusesAFileThatIsNotSarif() throws Exception {
		HttpResponse<String> response = upload("notes.txt", "hello");

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body()).contains("\"code\":\"not_sarif\"");
		assertThat(scans.count()).isZero();
	}

	@Test
	void refusesAnEmptyFile() throws Exception {
		assertThat(upload("empty.sarif", "").body()).contains("\"code\":\"not_sarif\"");
	}

	@Test
	void savesNothingWhenAReportIsRefused() throws Exception {
		String tooMany = "{\"runs\":[{\"tool\":{\"driver\":{\"name\":\"t\"}},\"results\":["
				+ String.join(",",
						java.util.Collections.nCopies(SarifParser.MAX_FINDINGS + 1,
								"{\"ruleId\":\"r\",\"message\":{\"text\":\"m\"}}"))
				+ "]}]}";

		HttpResponse<String> response = upload("big.sarif", tooMany);

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body()).contains("\"code\":\"too_many_findings\"");
		assertThat(scans.count()).isZero();
		assertThat(findings.count()).isZero();
	}

	@Autowired
	private SourceFileRepository sources;

	@Test
	void keepsTheSourceFilesOfTheFindingsWhenAnArchiveComesWithTheReport() throws Exception {
		byte[] archive = Uploads.zip(Map.of("project/src/main/java/com/example/UserRepository.java",
				"class UserRepository {}", "project/src/main/java/com/example/Unrelated.java", "class Unrelated {}"));

		HttpResponse<String> created = Uploads.upload(port, "semgrep.sarif", sample(), archive);

		assertThat(created.statusCode()).isEqualTo(201);
		assertThat(created.body()).contains("\"sourceFiles\":1");
		assertThat(sources.count()).isEqualTo(1);
		String listed = get("/" + id(created) + "/findings").body();
		assertThat(count(listed, "\"hasSource\":true")).isEqualTo(1);
		assertThat(count(listed, "\"hasSource\":false")).isEqualTo(4);
		// The content of a file is never part of the list.
		assertThat(listed).doesNotContain("class UserRepository");
	}

	@Test
	void savesNothingWhenTheSourceIsNotAZip() throws Exception {
		HttpResponse<String> response = Uploads.upload(port, "semgrep.sarif", sample(),
				"not a zip".getBytes(StandardCharsets.UTF_8));

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body()).contains("\"code\":\"not_a_zip\"");
		assertThat(scans.count()).isZero();
		assertThat(findings.count()).isZero();
	}

	@Test
	void deletesTheSourceFilesWithTheirScan() throws Exception {
		byte[] archive = Uploads.zip(Map.of("src/main/java/com/example/UserRepository.java", "class A {}"));
		String id = id(Uploads.upload(port, "semgrep.sarif", sample(), archive));

		send("DELETE", "/" + id);

		assertThat(sources.count()).isZero();
	}

	@Test
	void logsWhatTheImportRead() throws Exception {
		byte[] archive = Uploads.zip(Map.of("src/main/java/com/example/UserRepository.java", "class A {}"));
		String id = id(Uploads.upload(port, "semgrep.sarif", sample(), archive));

		String log = HttpClient.newHttpClient()
			.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/scans/" + id + "/activity"))
				.build(), HttpResponse.BodyHandlers.ofString())
			.body();

		assertThat(log).contains("\"code\":\"import.parsed\"", "\"file\":\"semgrep.sarif\"", "\"total\":5",
				"\"code\":\"import.source\"", "\"kept\":1", "\"wanted\":4");
	}

	@Autowired
	private org.springframework.jdbc.core.JdbcTemplate jdbc;

	@Test
	void leavesNoLogWhenAnImportIsRefused() throws Exception {
		Uploads.upload(port, "semgrep.sarif", sample(), "not a zip".getBytes(StandardCharsets.UTF_8));

		assertThat(jdbc.queryForObject("select count(*) from activity_event", Integer.class)).isZero();
	}

	@Test
	void deletesAScanWithItsFindings() throws Exception {
		String id = id(upload("semgrep.sarif", sample()));

		assertThat(send("DELETE", "/" + id).statusCode()).isEqualTo(204);

		assertThat(scans.count()).isZero();
		assertThat(findings.count()).isZero();
		assertThat(send("DELETE", "/" + id).statusCode()).isEqualTo(404);
		assertThat(get("/" + id + "/findings").statusCode()).isEqualTo(404);
	}

	@Test
	void listsTheScansWithTheNewestFirst() throws Exception {
		upload("first.sarif", sample());
		Thread.sleep(20);
		upload("second.sarif", sample());

		String body = get("").body();

		assertThat(body.indexOf("second.sarif")).isLessThan(body.indexOf("first.sarif"));
	}

	private static String sample() throws IOException {
		try (var in = SarifParserTests.sample()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static int count(String text, String part) {
		return text.split(Pattern.quote(part), -1).length - 1;
	}

	private static String id(HttpResponse<String> response) {
		Matcher matcher = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(response.body());
		assertThat(matcher.find()).as("an id in %s", response.body()).isTrue();
		return matcher.group(1);
	}

	private HttpResponse<String> upload(String fileName, String content) throws IOException, InterruptedException {
		String body = "--" + BOUNDARY + "\r\n" + "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName
				+ "\"\r\n" + "Content-Type: application/octet-stream\r\n\r\n" + content + "\r\n--" + BOUNDARY
				+ "--\r\n";
		HttpRequest request = HttpRequest.newBuilder(uri(""))
			.header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
			.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
			.build();
		return http.send(request, HttpResponse.BodyHandlers.ofString());
	}

	private HttpResponse<String> get(String path) throws IOException, InterruptedException {
		return send("GET", path);
	}

	private HttpResponse<String> send(String method, String path) throws IOException, InterruptedException {
		HttpRequest request = HttpRequest.newBuilder(uri(path))
			.method(method, HttpRequest.BodyPublishers.noBody())
			.build();
		return http.send(request, HttpResponse.BodyHandlers.ofString());
	}

	private URI uri(String path) {
		return URI.create("http://127.0.0.1:" + port + "/api/scans" + path);
	}
}
