package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;

import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/** Roadmap B5: a finding seen in several scans of a project is recognised as the same one. */
@PlatformTest
class FindingHistoryTests {

	private static final String PASSWORD = "test-only-password-5"; // gitleaks:allow

	private static final Pattern ID = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"");

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void theSameReportAgainIsKnownAndKeepsItsVerdictAndReview() throws IOException {
		TestSession owner = owner();
		String first = id(Uploads.upload(owner, "first.sarif", sample(), null).body());
		List<String> firstFindings = ids(get(owner, "/api/scans/" + first + "/findings").body());
		String md5 = findingWithRule(owner, first, "use-of-md5");
		giveVerdict(owner, first, md5, "TRUE_POSITIVE", "model-history");
		review(owner, md5, "TRUE_POSITIVE");

		HttpResponse<String> second = Uploads.upload(owner, "second.sarif", sample(), null);

		String secondId = id(second.body());
		// Nothing new, nothing gone: the same five findings.
		assertThat(second.body()).contains("\"newCount\":0", "\"goneCount\":0");
		String findings = get(owner, "/api/scans/" + secondId + "/findings").body();
		assertThat(count(findings, "\"seenBefore\":true")).isEqualTo(firstFindings.size());
		// The verdict and its review are carried over to the new finding.
		String verdicts = get(owner, "/api/scans/" + secondId + "/triage").body();
		assertThat(verdicts).contains("\"verdict\":\"TRUE_POSITIVE\"", "\"carriedOver\":true",
				"\"originFindingId\":\"" + md5 + "\"", "\"review\":{\"correctVerdict\":\"TRUE_POSITIVE\"");
		// The model is counted once, not once per scan.
		assertThat(get(owner, "/api/reviews/accuracy").body()).contains("\"model\":\"model-history\"",
				"\"reviewed\":1");
		assertThat(get(owner, "/api/scans/" + secondId + "/activity").body()).contains("import.compared");
	}

	@Test
	void theFirstScanOfAProjectIsNotCompared() throws IOException {
		TestSession owner = owner();
		HttpResponse<String> first = Uploads.upload(owner, "first.sarif", sample(), null);

		assertThat(first.body()).contains("\"newCount\":null", "\"goneCount\":null");
		assertThat(get(owner, "/api/scans/" + id(first.body()) + "/findings").body()).doesNotContain(
				"\"seenBefore\":true");
	}

	@Test
	void codeThatMovedIsStillTheSameFinding() throws IOException {
		TestSession owner = owner();
		Uploads.upload(owner, "first.sarif", sample(), source(23));

		// Seven lines were added above both findings with code.
		String moved = sample().replace("\"startLine\": 17", "\"startLine\": 24")
			.replace("\"region\": { \"startLine\": 23 }", "\"region\": { \"startLine\": 30 }");
		HttpResponse<String> second = Uploads.upload(owner, "second.sarif", moved, source(30));

		assertThat(second.body()).contains("\"newCount\":0", "\"goneCount\":0");
	}

	@Test
	void changedCodeIsANewFindingAndTheOldOneIsGone() throws IOException {
		TestSession owner = owner();
		String first = id(Uploads.upload(owner, "first.sarif", sample(), null).body());
		String md5 = findingWithRule(owner, first, "use-of-md5");
		giveVerdict(owner, first, md5, "TRUE_POSITIVE", "model-changed");

		String changed = sample().replace("MessageDigest.getInstance(\\\"MD5\\\")",
				"MessageDigest.getInstance(algorithm)");
		HttpResponse<String> second = Uploads.upload(owner, "second.sarif", changed, null);

		assertThat(second.body()).contains("\"newCount\":1", "\"goneCount\":1");
		String secondId = id(second.body());
		assertThat(count(get(owner, "/api/scans/" + secondId + "/findings").body(), "\"seenBefore\":false"))
			.isEqualTo(1);
		assertThat(get(owner, "/api/scans/" + secondId + "/triage").body()).doesNotContain("model-changed");
	}

	@Test
	void anotherProjectOrOrganisationDoesNotShareFindings() throws IOException {
		TestSession owner = owner();
		Uploads.upload(owner, "first.sarif", sample(), null);
		String other = id(post(owner, "/api/projects", "{\"name\":\"other-service\"}").body());

		HttpResponse<String> inOtherProject = uploadTo(owner, other, sample());
		TestSession stranger = owner();
		Uploads.upload(stranger, "first.sarif", sample(), null);
		String strangerSecond = id(Uploads.upload(stranger, "second.sarif", sample(), null).body());

		assertThat(inOtherProject.body()).contains("\"newCount\":null");
		assertThat(get(owner, "/api/scans/" + id(inOtherProject.body()) + "/findings").body())
			.doesNotContain("\"seenBefore\":true");
		// In its own project, the stranger's second report is compared with its own first one only.
		assertThat(get(stranger, "/api/scans").body()).contains("\"newCount\":0");
		assertThat(get(stranger, "/api/scans/" + strangerSecond + "/triage").body()).isEqualTo("[]");
	}

	@Test
	void aNewTriageReplacesTheCarriedVerdict() throws IOException {
		TestSession owner = owner();
		String first = id(Uploads.upload(owner, "first.sarif", sample(), null).body());
		String md5 = findingWithRule(owner, first, "use-of-md5");
		giveVerdict(owner, first, md5, "FALSE_POSITIVE", "model-old");
		String second = id(Uploads.upload(owner, "second.sarif", sample(), null).body());
		String laterMd5 = findingWithRule(owner, second, "use-of-md5");

		try (OrganisationContext.Scope scope = OrganisationContext.enter(owner.organisationId())) {
			jdbc.update("""
					update triage_result set verdict = 'TRUE_POSITIVE', model = 'model-new', origin_finding_id = null,
					       created_at = ? where finding_id = ?::uuid""",
					Timestamp.from(Instant.now().plusSeconds(5).truncatedTo(ChronoUnit.MICROS)), laterMd5);
		}

		String verdicts = get(owner, "/api/scans/" + second + "/triage").body();
		assertThat(verdicts).contains("\"model\":\"model-new\"", "\"carriedOver\":false");
		// The first report keeps its own verdict.
		assertThat(get(owner, "/api/scans/" + first + "/triage").body()).contains("\"model\":\"model-old\"");
	}

	// ----- helpers

	/** A zip with the file of the "verbose-error" finding, its code on the given line. */
	private static byte[] source(int line) {
		StringBuilder java = new StringBuilder();
		for (int i = 1; i < line; i++) {
			java.append("// line ").append(i).append('\n');
		}
		java.append("        e.printStackTrace(response.getWriter());\n");
		return Uploads.zip(Map.of("src/main/java/com/example/ErrorHandler.java", java.toString()));
	}

	private String findingWithRule(TestSession owner, String scan, String rule) {
		String body = get(owner, "/api/scans/" + scan + "/findings").body();
		Matcher matcher = Pattern.compile("\"id\":\"([0-9a-f-]{36})\",\"ruleId\":\"[^\"]*" + rule).matcher(body);
		assertThat(matcher.find()).as("a finding of %s in %s", rule, body).isTrue();
		return matcher.group(1);
	}

	private void giveVerdict(TestSession owner, String scan, String finding, String verdict, String model) {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(owner.organisationId())) {
			jdbc.update("""
					insert into triage_result (finding_id, scan_id, verdict, confidence, reason, provider_name, model,
					                           created_at, context_kind, context_lines)
					values (?::uuid, ?::uuid, ?, 80, 'reason', 'Provider', ?, ?, 'method', 10)""",
					finding, scan, verdict, model, Timestamp.from(Instant.now().truncatedTo(ChronoUnit.MICROS)));
		}
	}

	private HttpResponse<String> uploadTo(TestSession owner, String project, String sarif) {
		String boundary = "----history-test";
		String body = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"project\"\r\n\r\n" + project
				+ "\r\n--" + boundary
				+ "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"r.sarif\"\r\n"
				+ "Content-Type: application/octet-stream\r\n\r\n" + sarif + "\r\n--" + boundary + "--\r\n";
		return owner.send(owner.request("/api/scans")
			.header("Content-Type", "multipart/form-data; boundary=" + boundary)
			.POST(HttpRequest.BodyPublishers.ofString(body)));
	}

	private TestSession owner() {
		String email = "history-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("History company");
		return session;
	}

	private static HttpResponse<String> review(TestSession session, String findingId, String correct) {
		return post(session, "/api/findings/" + findingId + "/review", "{\"correctVerdict\":\"" + correct + "\"}");
	}

	private static String sample() throws IOException {
		try (InputStream in = FindingHistoryTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static int count(String text, String part) {
		return text.split(Pattern.quote(part), -1).length - 1;
	}

	private static String id(String body) {
		Matcher matcher = ID.matcher(body);
		assertThat(matcher.find()).as("an id in %s", body).isTrue();
		return matcher.group(1);
	}

	private static List<String> ids(String body) {
		List<String> ids = new ArrayList<>();
		Matcher matcher = ID.matcher(body);
		while (matcher.find()) {
			ids.add(matcher.group(1));
		}
		return ids;
	}

	private static HttpResponse<String> get(TestSession session, String path) {
		return session.send(session.request(path).GET());
	}

	private static HttpResponse<String> post(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(json)));
	}
}
