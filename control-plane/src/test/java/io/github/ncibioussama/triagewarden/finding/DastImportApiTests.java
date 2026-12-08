package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/** Roadmap B8a: a ZAP report is imported like a SARIF report, with its requests. */
@PlatformTest
class DastImportApiTests {

	private static final String PASSWORD = "test-only-password-7"; // gitleaks:allow

	/** Two instances of an SQL injection (on two ids) and one header warning. */
	private static final String ZAP = """
			{"@programName":"ZAP","@version":"2.16.1","site":[{"@name":"https://shop.example.test","alerts":[
			  {"pluginid":"40018","alertRef":"40018","name":"SQL Injection","riskcode":"3","confidence":"2",
			   "desc":"<p>SQL injection may be possible.</p>","cweid":"89","wascid":"19","instances":[
			    {"uri":"https://shop.example.test/api/products/12?sort=name","method":"GET","param":"sort",
			     "attack":"name' OR '1'='1","evidence":"You have an error in your SQL syntax"}]},
			  {"pluginid":"10021","alertRef":"10021","name":"X-Content-Type-Options Header Missing","riskcode":"1",
			   "desc":"<p>The header is not set.</p>","cweid":"693","instances":[
			    {"uri":"https://shop.example.test/","method":"GET","param":"x-content-type-options",
			     "attack":"","evidence":""}]}
			]}]}""";

	@Value("${local.server.port}")
	private int port;

	@Test
	void importsEachAlertWithTheRequestThatShowedIt() throws Exception {
		TestSession owner = owner();
		HttpResponse<String> report = Uploads.upload(owner, "zap.json", ZAP, null);

		assertThat(report.statusCode()).as(report.body()).isEqualTo(201);
		assertThat(report.body()).contains("\"tool\":\"ZAP 2.16.1\"", "\"total\":2", "\"high\":1", "\"low\":1");
		String scan = id(report.body());
		String findings = get(owner, "/api/scans/" + scan + "/findings");
		assertThat(findings).contains("\"ruleId\":\"zap.40018\"",
				"\"message\":\"SQL Injection. SQL injection may be possible.\"", "\"filePath\":null",
				"\"method\":\"GET\"", "\"url\":\"https://shop.example.test/api/products/12?sort=name\"",
				"\"param\":\"sort\"", "\"attack\":\"name' OR '1'='1\"",
				"\"evidence\":\"You have an error in your SQL syntax\"")
			// The CWE groups the alert under the OWASP Top 10 (roadmap B7).
			.contains("\"themeItems\":[\"A05\"]");
		// What the scanner sent and saw is the client's data: encrypted at rest.
		assertThat(stored(scan, "web_url")).startsWith("twenc1:").doesNotContain("shop.example.test");
		assertThat(stored(scan, "web_evidence")).startsWith("twenc1:");
	}

	@Test
	void theSameAlertOnAnotherIdOrHostIsRecognisedInTheNextScan() {
		TestSession owner = owner();
		Uploads.upload(owner, "first.json", ZAP, null);
		String again = ZAP.replace("https://shop.example.test/api/products/12", "https://staging.example.test/api/products/99")
			.replace("name' OR '1'='1", "name' AND 1=2--");

		String second = Uploads.upload(owner, "second.json", again, null).body();

		assertThat(second).contains("\"newCount\":0", "\"goneCount\":0");
	}

	@Test
	void aThemeScanKeepsTheAlertsOfItsItem() {
		TestSession owner = owner();
		HttpResponse<String> report = Uploads.upload(owner, "/api/scans?theme=owasp-top10-2025/A05", "zap.json", ZAP,
				null);

		assertThat(report.body()).contains("\"total\":1");
	}

	@Test
	void refusesAFileThatIsNeitherSarifNorZap() {
		HttpResponse<String> report = Uploads.upload(owner(), "x.json", "{\"hello\":[]}", null);

		assertThat(report.statusCode()).isEqualTo(400);
		assertThat(report.body()).contains("not_sarif");
	}

	@Test
	void withTheSourceCodeAnAlertPointsToTheMethodThatHandlesItsUrl() throws Exception {
		TestSession owner = owner();
		byte[] source = zip("shop-main/src/main/java/shop/ProductController.java", """
				package shop;

				@RestController
				@RequestMapping("/api/products")
				class ProductController {

					@GetMapping("/{id}")
					Product one(@PathVariable Long id, @RequestParam String sort) {
						return jdbc.query("select * from product where id = " + id + " order by " + sort);
					}
				}
				""", "shop-main/src/main/java/shop/Unused.java", """
				class Unused {
					@GetMapping("/elsewhere")
					String other() {
						return "x";
					}
				}
				""");

		HttpResponse<String> report = Uploads.upload(owner, "zap.json", ZAP, source);

		assertThat(report.statusCode()).as(report.body()).isEqualTo(201);
		String scan = id(report.body());
		String findings = get(owner, "/api/scans/" + scan + "/findings");
		assertThat(findings).contains(
				"\"filePath\":\"shop-main/src/main/java/shop/ProductController.java\",\"startLine\":8,\"endLine\":10",
				"\"hasSource\":true");
		// The header alert on "/" has no handler in this code.
		assertThat(findings).contains("\"ruleId\":\"zap.10021\"");
		assertThat(get(owner, "/api/scans/" + scan + "/activity")).contains("import.routes", "\"linked\":1",
				"\"alerts\":2");
		// Only the file a finding points to is kept, not every file with routes.
		assertThat(report.body()).contains("\"sourceFiles\":1");
	}

	@Test
	void aCodeFindingAndAnAlertOnTheSameMethodAndWeaknessAreLinkedAndComeFirst() throws Exception {
		TestSession owner = owner();
		// A code scan: the SQL injection in the method, and a more serious finding elsewhere.
		String sarif = """
				{"version":"2.1.0","runs":[{"tool":{"driver":{"name":"Opengrep","rules":[
				  {"id":"java.sqli","properties":{"tags":["CWE-89","OWASP-A05:2025-Injection"]}},
				  {"id":"java.secret","properties":{"tags":["CWE-798"],"security-severity":"9.5"}}]}},"results":[
				  {"ruleId":"java.sqli","level":"error","message":{"text":"SQL built from input"},
				   "locations":[{"physicalLocation":{"artifactLocation":{"uri":"src/main/java/shop/ProductController.java"},
				   "region":{"startLine":9}}}]},
				  {"ruleId":"java.secret","level":"error","message":{"text":"Hard-coded password"},
				   "locations":[{"physicalLocation":{"artifactLocation":{"uri":"src/main/java/shop/Config.java"},
				   "region":{"startLine":3}}}]}]}]}""";
		String codeScan = id(Uploads.upload(owner, "code.sarif", sarif, null).body());

		HttpResponse<String> zap = Uploads.upload(owner, "zap.json", ZAP, zip(
				"shop-main/src/main/java/shop/ProductController.java", """
						package shop;

						@RestController
						@RequestMapping("/api/products")
						class ProductController {

							@GetMapping("/{id}")
							Product one(@PathVariable Long id, @RequestParam String sort) {
								return jdbc.query("select * from product where id = " + id + " order by " + sort);
							}
						}
						"""));
		String zapScan = id(zap.body());

		// The ZAP alert names the code finding, and the other way round.
		String alerts = get(owner, "/api/scans/" + zapScan + "/findings");
		assertThat(alerts).contains("\"alsoFound\":[{", "\"scanName\":\"code.sarif\"", "\"ruleId\":\"java.sqli\"");
		String code = get(owner, "/api/scans/" + codeScan + "/findings");
		// Found by both: first, before the critical finding found only by the code scan.
		assertThat(code.indexOf("\"ruleId\":\"java.sqli\"")).isLessThan(code.indexOf("\"ruleId\":\"java.secret\""));
		assertThat(code).contains("\"scanName\":\"zap.json\"", "\"method\":\"GET\"",
				"\"url\":\"https://shop.example.test/api/products/12?sort=name\"");
		assertThat(get(owner, "/api/scans/" + zapScan + "/activity")).contains("import.linked", "\"links\":1",
				"\"other\":\"code.sarif\"");
	}

	// ----- helpers

	private static byte[] zip(String... namesAndContents) throws java.io.IOException {
		java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
		try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes)) {
			for (int i = 0; i < namesAndContents.length; i += 2) {
				zip.putNextEntry(new java.util.zip.ZipEntry(namesAndContents[i]));
				zip.write(namesAndContents[i + 1].getBytes(java.nio.charset.StandardCharsets.UTF_8));
				zip.closeEntry();
			}
		}
		return bytes.toByteArray();
	}

	private TestSession owner() {
		String email = "dast-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("Dast company");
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

	/** A column of the SQL injection alert as the database holds it, past row-level security. */
	private static String stored(String scan, String column) throws Exception {
		try (Connection db = DriverManager.getConnection(TestInfra.POSTGRES.getJdbcUrl(),
				TestInfra.POSTGRES.getUsername(), TestInfra.POSTGRES.getPassword());
				PreparedStatement query = db.prepareStatement(
						"select " + column + " from finding where scan_id = ?::uuid and rule_id = 'zap.40018'")) {
			query.setString(1, scan);
			try (ResultSet row = query.executeQuery()) {
				assertThat(row.next()).isTrue();
				return row.getString(1);
			}
		}
	}
}
