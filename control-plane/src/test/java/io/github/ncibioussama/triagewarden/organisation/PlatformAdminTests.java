package io.github.ncibioussama.triagewarden.organisation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/**
 * The platform admin console: organisations and counts, suspension, and
 * never any organisation's content.
 */
@PlatformTest
class PlatformAdminTests {

	private static final String PASSWORD = "test-only-password-6"; // gitleaks:allow

	private static final String SOURCE = "class SecretSauce { String q = \"select hidden\"; }";

	@Value("${local.server.port}")
	private int port;

	@Test
	void onlyPlatformAdminsUseThePlatformApi() {
		TestSession owner = owner("owner");

		assertThat(get(owner, "/api/platform/organisations").statusCode()).isEqualTo(403);
		assertThat(get(owner, "/api/platform/summary").statusCode()).isEqualTo(403);
		assertThat(get(owner, "/api/me").body()).contains("\"platformAdmin\":false");
		assertThat(get(admin(), "/api/me").body()).contains("\"platformAdmin\":true");
	}

	@Test
	void seesOrganisationsAndCountsButNeverTheirContent() throws IOException {
		TestSession owner = owner("owner");
		byte[] zip = Uploads.zip(Map.of("src/main/java/com/example/UserRepository.java", SOURCE));
		Uploads.upload(owner, "secret-report.sarif", sample(), zip);
		post(owner, "/api/settings/llm-providers", "{\"name\":\"Private provider\",\"kind\":\"OPENAI_COMPATIBLE\","
				+ "\"baseUrl\":\"https://api.groq.com/openai/v1\",\"model\":\"m\",\"apiKey\":\"gsk_never_shown_1\"}");
		UUID organisation = owner.organisationId();
		TestSession admin = admin();

		String list = get(admin, "/api/platform/organisations").body();
		String mine = list.substring(list.indexOf("\"id\":\"" + organisation + "\""));
		mine = mine.substring(0, mine.indexOf('}') + 1);

		assertThat(mine).contains("\"name\":\"Company\"", "\"members\":1", "\"reports\":1", "\"findings\":5",
				"\"suspended\":false", owner.email());
		assertThat(list).doesNotContain("secret-report", "SecretSauce", "UserRepository", "java.sqli",
				"Private provider", "gsk_", "api.groq.com", "twenc1:");
		assertThat(get(admin, "/api/platform/summary").body()).contains("\"organisations\":", "\"people\":");
	}

	@Test
	void aPlatformAdminHasNoAccessToTheDataOfAnOrganisation() throws IOException {
		TestSession owner = owner("owner");
		String scan = id(Uploads.upload(owner, "a.sarif", sample(), null).body());
		TestSession admin = admin();

		assertThat(get(admin, "/api/scans").body()).contains("no_organisation");
		assertThat(get(admin, "/api/scans/" + scan + "/findings").statusCode()).isEqualTo(403);
		assertThat(get(admin, "/api/settings/llm-providers").statusCode()).isEqualTo(403);
		assertThat(get(admin, "/api/organisation/audit").statusCode()).isEqualTo(403);
	}

	@Test
	void suspendsAndResumesAnOrganisationAndTellsItsOwners() {
		TestSession owner = owner("owner");
		UUID organisation = owner.organisationId();
		TestSession admin = admin();

		HttpResponse<String> suspended = post(admin, "/api/platform/organisations/" + organisation + "/suspend", "");

		assertThat(suspended.statusCode()).isEqualTo(200);
		assertThat(suspended.body()).contains("\"suspended\":true");
		HttpResponse<String> refused = get(owner, "/api/scans");
		assertThat(refused.statusCode()).isEqualTo(403);
		assertThat(refused.body()).contains("organisation_suspended");
		assertThat(get(owner, "/api/me").body()).contains("\"suspended\":true");

		post(admin, "/api/platform/organisations/" + organisation + "/resume", "");

		assertThat(get(owner, "/api/scans").statusCode()).isEqualTo(200);
		String audit = get(owner, "/api/organisation/audit").body();
		assertThat(audit).contains("\"action\":\"platform.resumed\"", "\"action\":\"platform.suspended\"",
				"\"actor\":\"" + admin.email() + "\"");
	}

	@Test
	void setsTheMonthlyTokenLimitOfAnOrganisation() {
		TestSession owner = owner("owner");
		UUID organisation = owner.organisationId();
		TestSession admin = admin();
		String path = "/api/platform/organisations/" + organisation + "/limit";

		HttpResponse<String> set = put(admin, path, "{\"monthlyTokens\":500000}");

		assertThat(set.statusCode()).isEqualTo(200);
		assertThat(set.body()).contains("\"monthlyTokenLimit\":500000", "\"ownLimit\":true", "\"tokensThisMonth\":0");
		assertThat(get(owner, "/api/usage").body()).contains("\"limit\":500000", "\"remaining\":500000");
		assertThat(put(admin, path, "{\"monthlyTokens\":-1}").body()).contains("limit_invalid");
		assertThat(put(admin, path, "{\"monthlyTokens\":null}").body()).contains("\"monthlyTokenLimit\":2000000",
				"\"ownLimit\":false");
		assertThat(get(owner, "/api/organisation/audit").body()).contains("\"action\":\"platform.limit_changed\"",
				"\"to\":\"500000\"");
		assertThat(put(owner, path, "{\"monthlyTokens\":99999999}").statusCode()).isEqualTo(403);
	}

	@Test
	void refusesAnUnknownOrganisation() {
		HttpResponse<String> response = post(admin(), "/api/platform/organisations/" + UUID.randomUUID() + "/suspend",
				"");

		assertThat(response.statusCode()).isEqualTo(404);
		assertThat(response.body()).contains("organisation_not_found");
	}

	// ----- helpers

	private TestSession owner(String name) {
		String email = name + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("Company");
		return session;
	}

	/** A platform admin with no organisation of their own. */
	private TestSession admin() {
		String email = "platform-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestInfra.grantRealmRole(email, PlatformAdmin.KEYCLOAK_ROLE);
		return TestSession.login(port, email, PASSWORD);
	}

	private static String sample() throws IOException {
		try (InputStream in = PlatformAdminTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String id(String body) {
		var matcher = java.util.regex.Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(body);
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	private static HttpResponse<String> get(TestSession session, String path) {
		return session.send(session.request(path).GET());
	}

	private static HttpResponse<String> put(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.PUT(HttpRequest.BodyPublishers.ofString(json)));
	}

	private static HttpResponse<String> post(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(json)));
	}
}
