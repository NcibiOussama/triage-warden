package io.github.ncibioussama.triagewarden.triage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntimeHealth;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/** The level of a provider decides whether it may triage (roadmap D1c, part 2). */
@PlatformTest
@TestPropertySource(properties = "triagewarden.qualification.enforce=true")
class LevelEnforcementTests {

	private static final String PASSWORD = "test-only-password-10"; // gitleaks:allow

	static class AlwaysReal implements AgentRuntime {

		@Override
		public AgentRuntimeHealth health() {
			return new AgentRuntimeHealth(true, "test");
		}

		@Override
		public TriageAnswer triage(TriageRequest request) {
			return new TriageAnswer("true_positive", 90, "Because.", "snippet", 1);
		}
	}

	@TestConfiguration
	static class Fakes {

		@Bean
		@Primary
		AlwaysReal alwaysReal() {
			return new AlwaysReal();
		}
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	private record Setup(TestSession owner, String provider, String finding) {
	}

	private Setup ownerWithProviderAndFinding() throws IOException {
		TestSession owner = session("owner");
		owner.ensureOrganisation("Levels company");
		String provider = id(post(owner, "/api/settings/llm-providers", PROVIDER.formatted("model-a")).body());
		String scan = id(Uploads.upload(owner, "levels.sarif", sample(), null).body());
		String finding = id(get(owner, "/api/scans/" + scan + "/findings").body());
		return new Setup(owner, provider, finding);
	}

	private static final String PROVIDER = """
			{"name":"Candidate","kind":"OPENAI_COMPATIBLE","baseUrl":"https://api.groq.com/openai/v1",
			 "model":"%s","apiKey":"client-key-123"}""";

	private void setLevel(Setup setup, String level) {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(setup.owner().organisationId())) {
			jdbc.update("update llm_provider set level = ? where id = ?::uuid", level, setup.provider());
		}
	}

	@Test
	void aProviderNotMeasuredNeedsAnAdminToAcceptTheRisk() throws IOException {
		Setup setup = ownerWithProviderAndFinding();

		HttpResponse<String> refused = triage(setup);
		assertThat(refused.statusCode()).isEqualTo(409);
		assertThat(refused.body()).contains("\"code\":\"model_unconfirmed\"");

		HttpResponse<String> accepted = post(setup.owner(),
				"/api/settings/llm-providers/" + setup.provider() + "/accept-warning", "");
		assertThat(accepted.body()).contains("\"warningAcceptedBy\":\"" + setup.owner().email() + "\"");

		HttpResponse<String> triaged = triage(setup);
		assertThat(triaged.statusCode()).isEqualTo(200);
		// Its verdicts are those of an unverified model.
		assertThat(triaged.body()).contains("\"modelLevel\":\"UNMEASURED\"");
		assertThat(get(setup.owner(), "/api/organisation/audit").body())
			.contains("\"action\":\"provider.warning_accepted\"");
	}

	@Test
	void aBlockedProviderNeverTriagesNorBecomesTheDefault() throws IOException {
		Setup setup = ownerWithProviderAndFinding();
		setLevel(setup, "BLOCKED");

		assertThat(triage(setup).body()).contains("\"code\":\"model_blocked\"");
		assertThat(post(setup.owner(), "/api/settings/llm-providers/" + setup.provider() + "/accept-warning", "")
			.body()).contains("\"code\":\"model_blocked\"");
		String other = id(post(setup.owner(), "/api/settings/llm-providers",
				PROVIDER.replace("Candidate", "Other").formatted("model-b")).body());
		post(setup.owner(), "/api/settings/llm-providers/" + other + "/default", "");
		assertThat(post(setup.owner(), "/api/settings/llm-providers/" + setup.provider() + "/default", "").body())
			.contains("\"code\":\"model_blocked\"");
	}

	@Test
	void aRecommendedProviderTriagesWithoutAnyStep() throws IOException {
		Setup setup = ownerWithProviderAndFinding();
		setLevel(setup, "RECOMMENDED");

		HttpResponse<String> triaged = triage(setup);

		assertThat(triaged.statusCode()).isEqualTo(200);
		assertThat(triaged.body()).contains("\"modelLevel\":\"RECOMMENDED\"");
	}

	@Test
	void aNewModelForgetsTheAcceptedRisk() throws IOException {
		Setup setup = ownerWithProviderAndFinding();
		post(setup.owner(), "/api/settings/llm-providers/" + setup.provider() + "/accept-warning", "");
		assertThat(triage(setup).statusCode()).isEqualTo(200);

		HttpResponse<String> changed = put(setup.owner(), "/api/settings/llm-providers/" + setup.provider(),
				PROVIDER.formatted("model-changed").replace("client-key-123", ""));

		assertThat(changed.body()).contains("\"warningAcceptedBy\":null");
		assertThat(triage(setup).body()).contains("\"code\":\"model_unconfirmed\"");
	}

	@Test
	void onlyAnAdminAcceptsTheRisk() throws IOException {
		Setup setup = ownerWithProviderAndFinding();
		TestSession reviewer = session("reviewer");
		String token = token(post(setup.owner(), "/api/organisation/invitations",
				"{\"email\":\"" + reviewer.email() + "\",\"role\":\"REVIEWER\"}").body());
		post(reviewer, "/api/invitations/accept", "{\"token\":\"" + token + "\"}");

		assertThat(post(reviewer, "/api/settings/llm-providers/" + setup.provider() + "/accept-warning", "")
			.statusCode()).isEqualTo(403);
	}

	// ----- helpers

	private HttpResponse<String> triage(Setup setup) {
		return post(setup.owner(), "/api/findings/" + setup.finding() + "/triage", "{}");
	}

	private TestSession session(String name) {
		String email = name + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		return TestSession.login(port, email, PASSWORD);
	}

	private static String sample() throws IOException {
		try (InputStream in = LevelEnforcementTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String id(String body) {
		Matcher matcher = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(body);
		assertThat(matcher.find()).as("an id in %s", body).isTrue();
		return matcher.group(1);
	}

	private static String token(String body) {
		Matcher matcher = Pattern.compile("\"token\":\"([A-Za-z0-9_-]+)\"").matcher(body);
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	private static HttpResponse<String> get(TestSession session, String path) {
		return session.send(session.request(path).GET());
	}

	private static HttpResponse<String> post(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(json)));
	}

	private static HttpResponse<String> put(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.PUT(HttpRequest.BodyPublishers.ofString(json)));
	}
}
