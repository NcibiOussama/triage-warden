package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/**
 * Roadmap B7: a scan looks for a whole list or one item of it, keeps only
 * those findings, and groups them by item.
 */
@PlatformTest
class ThemeScanApiTests {

	private static final String PASSWORD = "test-only-password-6"; // gitleaks:allow

	/** An injection, a weak hash, a vulnerable library and a finding with no known class. */
	private static final String SARIF = """
			{"version":"2.1.0","runs":[{"tool":{"driver":{"name":"Opengrep","rules":[
			  {"id":"sqli","properties":{"tags":["CWE-89","OWASP-A05:2025-Injection","security"]}},
			  {"id":"md5","properties":{"tags":["CWE-327","OWASP-A04:2025-Cryptographic Failures"]}},
			  {"id":"CVE-2018-1000656","properties":{"tags":["vulnerability","security","HIGH"]}},
			  {"id":"style","properties":{"tags":["security"]}}
			]}},"results":[
			  {"ruleId":"sqli","level":"error","message":{"text":"SQL built from input"},
			   "locations":[{"physicalLocation":{"artifactLocation":{"uri":"app.py"},"region":{"startLine":7}}}]},
			  {"ruleId":"md5","level":"warning","message":{"text":"MD5"},
			   "locations":[{"physicalLocation":{"artifactLocation":{"uri":"app.py"},"region":{"startLine":9}}}]},
			  {"ruleId":"CVE-2018-1000656","level":"error","message":{"text":"flask 0.12"},
			   "locations":[{"physicalLocation":{"artifactLocation":{"uri":"requirements.txt"},"region":{"startLine":1}}}]},
			  {"ruleId":"style","level":"note","message":{"text":"x"},
			   "locations":[{"physicalLocation":{"artifactLocation":{"uri":"app.py"},"region":{"startLine":2}}}]}
			]}]}""";

	@Value("${local.server.port}")
	private int port;

	@Test
	void withoutAThemeEveryFindingIsKeptAndGroupedByTheOwaspTop10() {
		TestSession owner = owner();
		HttpResponse<String> report = Uploads.upload(owner, "app.sarif", SARIF, null);
		assertThat(report.statusCode()).as(report.body()).isEqualTo(201);
		String scan = id(report.body());
		assertThat(report.body()).contains("\"total\":4", "\"theme\":null");

		assertThat(get(owner, "/api/scans/" + scan + "/themes")).contains("\"theme\":null",
				"\"listId\":\"owasp-top10-2025\"", "{\"id\":\"A05\",\"title\":\"Injection\",\"count\":1}",
				"{\"id\":\"A04\",\"title\":\"Cryptographic Failures\",\"count\":1}",
				"{\"id\":\"A03\",\"title\":\"Software Supply Chain Failures\",\"count\":1}", "\"ungrouped\":1");
		String injection = get(owner, "/api/scans/" + scan + "/findings?item=A05");
		assertThat(injection).contains("\"total\":1", "\"ruleId\":\"sqli\"", "\"themeItems\":[\"A05\"]");
	}

	@Test
	void aScanForOneItemKeepsOnlyItsFindings() {
		TestSession owner = owner();
		HttpResponse<String> report = Uploads.upload(owner, "/api/scans?theme=owasp-top10-2025/A05", "app.sarif",
				SARIF, null);

		assertThat(report.statusCode()).as(report.body()).isEqualTo(201);
		assertThat(report.body()).contains("\"total\":1", "\"theme\":\"owasp-top10-2025/A05\"");
		String scan = id(report.body());
		assertThat(get(owner, "/api/scans/" + scan + "/themes"))
			.contains("\"items\":[{\"id\":\"A05\",\"title\":\"Injection\",\"count\":1}]");
		assertThat(get(owner, "/api/scans/" + scan + "/activity")).contains("scan.theme");
	}

	@Test
	void aScanForAWholeListKeepsWhatIsInTheList() {
		TestSession owner = owner();
		HttpResponse<String> report = Uploads.upload(owner, "/api/scans?theme=cwe-top25-2024", "app.sarif", SARIF,
				null);

		// Only the SQL injection is in the CWE Top 25 (MD5 and the library are not).
		assertThat(report.body()).contains("\"total\":1");
		assertThat(get(owner, "/api/scans/" + id(report.body()) + "/themes")).contains(
				"\"listId\":\"cwe-top25-2024\"", "{\"id\":\"CWE-89\",\"title\":\"#3 SQL Injection\",\"count\":1}");
	}

	@Test
	void refusesAnUnknownThemeOrItem() {
		TestSession owner = owner();

		assertThat(Uploads.upload(owner, "/api/scans?theme=made-up", "a.sarif", SARIF, null).body())
			.contains("theme_unknown");
		assertThat(Uploads.upload(owner, "/api/scans?theme=owasp-top10-2025/A99", "a.sarif", SARIF, null).body())
			.contains("theme_unknown");
		String scan = id(Uploads.upload(owner, "a.sarif", SARIF, null).body());
		HttpResponse<String> wrongItem = owner.send(owner.request("/api/scans/" + scan + "/findings?item=A%25").GET());
		assertThat(wrongItem.statusCode()).isEqualTo(400);
		assertThat(wrongItem.body()).contains("item_unknown");
	}

	@Test
	void listsTheListsWithoutTheAgentsChecklists() {
		String lists = get(owner(), "/api/themes");

		assertThat(lists).contains("\"id\":\"owasp-top10-2025\"", "\"id\":\"owasp-llm-top10-2025\"",
				"\"id\":\"owasp-api-top10-2023\"", "\"id\":\"cwe-top25-2024\"",
				"{\"id\":\"LLM01\",\"title\":\"Prompt Injection\"}")
			.doesNotContain("checklist", "match");
	}

	@Test
	void aThemeScanIsComparedOnlyWithTheLastScanForTheSameTheme() {
		TestSession owner = owner();
		Uploads.upload(owner, "everything.sarif", SARIF, null);

		String first = Uploads.upload(owner, "/api/scans?theme=owasp-top10-2025/A05", "a.sarif", SARIF, null).body();
		String second = Uploads.upload(owner, "/api/scans?theme=owasp-top10-2025/A05", "b.sarif", SARIF, null).body();

		// The first A05 scan has no earlier A05 scan: nothing to compare with, not "3 gone".
		assertThat(first).contains("\"newCount\":null", "\"goneCount\":null");
		assertThat(second).contains("\"newCount\":0", "\"goneCount\":0");
	}

	// ----- helpers

	private TestSession owner() {
		String email = "theme-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("Theme company");
		return session;
	}

	private static String get(TestSession session, String path) {
		HttpResponse<String> response = session.send(session.request(path).GET());
		assertThat(response.statusCode()).as(path + " " + response.body()).isEqualTo(200);
		return response.body();
	}

	private static String id(String body) {
		Matcher id = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(body);
		assertThat(id.find()).as(body).isTrue();
		return id.group(1);
	}
}
