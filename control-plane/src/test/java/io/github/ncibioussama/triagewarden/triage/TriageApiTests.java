package io.github.ncibioussama.triagewarden.triage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntimeHealth;

/**
 * Tests the whole triage path of the control plane through real HTTP calls.
 * The agent runtime is replaced by a fake that plays the Python service: it
 * uses the session token to call the LLM gateway, as the real one does. The
 * provider is a local server.
 */
@PlatformTest
@TestPropertySource(properties = "triagewarden.llm.allowed-insecure-hosts=127.0.0.1")
class TriageApiTests {

	private static final String KEY = "gsk_made_up_key_for_the_triage_test"; // gitleaks:allow

	/** What the fake agent runtime does on its next call. */
	static class FakeAgentRuntime implements AgentRuntime {

		volatile TriageRequest lastRequest;

		volatile TriageAnswer answer;

		volatile String failure;

		/** Set to call the LLM gateway with the session token, like the Python service. */
		volatile Integer gatewayPort;

		volatile HttpResponse<String> gatewayResponse;

		@Override
		public AgentRuntimeHealth health() {
			return new AgentRuntimeHealth(true, "test");
		}

		@Override
		public TriageAnswer triage(TriageRequest request) {
			lastRequest = request;
			if (gatewayPort != null) {
				gatewayResponse = callGateway(gatewayPort, request.sessionToken());
			}
			if (failure != null) {
				throw new AgentRuntimeException(failure);
			}
			return answer;
		}
	}

	@TestConfiguration
	static class Fakes {

		@Bean
		@Primary
		FakeAgentRuntime fakeAgentRuntime() {
			return new FakeAgentRuntime();
		}
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private FakeAgentRuntime agent;

	@Autowired
	private JdbcTemplate jdbc;

	private static final HttpClient HTTP = HttpClient.newHttpClient();

	private String findingId;

	/** The test itself reads the database as the owner's organisation (row-level security). */
	private OrganisationContext.Scope asOwner;

	@AfterEach
	void leaveTheOwnersOrganisation() {
		asOwner.close();
	}

	private String scanId;

	@BeforeEach
	void aCleanDatabaseWithOneReport() throws Exception {
		asOwner = OrganisationContext.enter(session().organisationId());
		jdbc.update("update organisation set monthly_token_limit = null where id = ?", session().organisationId());
		jdbc.update("delete from scan");
		jdbc.update("delete from llm_provider");
		agent.lastRequest = null;
		agent.failure = null;
		agent.gatewayPort = null;
		agent.gatewayResponse = null;
		agent.answer = new AgentRuntime.TriageAnswer("true_positive", 91, "User input reaches the SQL query.", "method", 42);

		String sarif = """
				{"runs":[{"tool":{"driver":{"name":"Semgrep OSS"}},"results":[{"ruleId":"java.sqli",
				"message":{"text":"SQL built from input"},"level":"error","locations":[{"physicalLocation":{
				"artifactLocation":{"uri":"src/UserRepository.java"},"region":{"startLine":88,
				"snippet":{"text":"String sql = base + name;"}}}}]}]}]}""";
		String boundary = "----test";
		String body = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"r.sarif\"\r\n"
				+ "Content-Type: application/octet-stream\r\n\r\n" + sarif + "\r\n--" + boundary + "--\r\n";
		HttpResponse<String> created = session().send(session().request("/api/scans")
			.header("Content-Type", "multipart/form-data; boundary=" + boundary)
			.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)));
		scanId = id(created.body());
		findingId = id(send("GET", "/api/scans/" + scanId + "/findings", null).body());
	}

	@Test
	void needsAProvider() throws Exception {
		HttpResponse<String> response = send("POST", "/api/findings/" + findingId + "/triage", "{}");

		assertThat(response.statusCode()).isEqualTo(409);
		assertThat(response.body()).contains("\"code\":\"no_provider\"");
		assertThat(agent.lastRequest).isNull();
	}

	@Test
	void sendsTheFindingButNeverTheKeyToTheAgentRuntime() throws Exception {
		addProvider("http://127.0.0.1:9/v1");

		HttpResponse<String> response = send("POST", "/api/findings/" + findingId + "/triage",
				"{\"language\":\"fr\"}");

		assertThat(response.statusCode()).isEqualTo(200);
		AgentRuntime.TriageRequest sent = agent.lastRequest;
		assertThat(sent.ruleId()).isEqualTo("java.sqli");
		assertThat(sent.message()).isEqualTo("SQL built from input");
		assertThat(sent.severity()).isEqualTo("HIGH");
		assertThat(sent.filePath()).isEqualTo("src/UserRepository.java");
		assertThat(sent.startLine()).isEqualTo(88);
		assertThat(sent.snippet()).isEqualTo("String sql = base + name;");
		assertThat(sent.language()).isEqualTo("fr");
		assertThat(sent.sessionToken()).isNotBlank().isNotEqualTo(KEY);
		assertThat(sent.toString()).doesNotContain(sent.sessionToken());
	}

	@Test
	void sendsTheSourceFileToTheAgentRuntimeWhenItWasUploaded() throws Exception {
		addProvider("http://127.0.0.1:9/v1");
		String sarif = """
				{"runs":[{"tool":{"driver":{"name":"Semgrep OSS"}},"results":[{"ruleId":"java.sqli",
				"message":{"text":"SQL built from input"},"locations":[{"physicalLocation":{
				"artifactLocation":{"uri":"src/Repo.java"},"region":{"startLine":3,"endLine":4}}}]}]}]}""";
		String file = "class Repo {\n  void find(String name) {\n    String sql = base\n        + name;\n  }\n}\n";
		String scan = id(io.github.ncibioussama.triagewarden.testsupport.Uploads
			.upload(session(), "with-source.sarif", sarif,
					io.github.ncibioussama.triagewarden.testsupport.Uploads.zip(java.util.Map.of("app/src/Repo.java", file)))
			.body());
		String withSource = id(send("GET", "/api/scans/" + scan + "/findings", null).body());

		HttpResponse<String> response = send("POST", "/api/findings/" + withSource + "/triage", null);

		assertThat(agent.lastRequest.sourceContent()).isEqualTo(file);
		assertThat(agent.lastRequest.startLine()).isEqualTo(3);
		assertThat(agent.lastRequest.endLine()).isEqualTo(4);
		assertThat(response.body()).contains("\"contextKind\":\"method\"", "\"contextLines\":42");
	}

	@Test
	void sendsNoSourceWhenOnlyTheReportWasUploaded() throws Exception {
		addProvider("http://127.0.0.1:9/v1");

		send("POST", "/api/findings/" + findingId + "/triage", null);

		assertThat(agent.lastRequest.sourceContent()).isNull();
	}

	@Test
	void replacesAnUnknownContextKindOfTheAgentRuntime() throws Exception {
		addProvider("http://127.0.0.1:9/v1");
		agent.answer = new AgentRuntime.TriageAnswer("true_positive", 90, "r", "<b>everything</b>", -5);

		HttpResponse<String> response = send("POST", "/api/findings/" + findingId + "/triage", null);

		assertThat(response.body()).contains("\"contextKind\":\"snippet\"", "\"contextLines\":0");
	}

	@Test
	void savesTheVerdictAndListsItForTheScan() throws Exception {
		addProvider("http://127.0.0.1:9/v1");

		HttpResponse<String> response = send("POST", "/api/findings/" + findingId + "/triage", null);

		assertThat(response.body()).contains("\"verdict\":\"TRUE_POSITIVE\"", "\"confidence\":91",
				"\"reason\":\"User input reaches the SQL query.\"", "\"providerName\":\"Test\"",
				"\"model\":\"test-model\"");
		assertThat(response.body()).doesNotContain(KEY);
		String listed = send("GET", "/api/scans/" + scanId + "/triage", null).body();
		assertThat(listed).contains("\"findingId\":\"" + findingId + "\"", "\"verdict\":\"TRUE_POSITIVE\"");
	}

	@Test
	void replacesTheVerdictOnASecondTriage() throws Exception {
		addProvider("http://127.0.0.1:9/v1");
		send("POST", "/api/findings/" + findingId + "/triage", null);
		agent.answer = new AgentRuntime.TriageAnswer("false_positive", 70, "The value is a constant.", "snippet", 1);

		send("POST", "/api/findings/" + findingId + "/triage", null);

		String listed = send("GET", "/api/scans/" + scanId + "/triage", null).body();
		assertThat(listed).contains("\"verdict\":\"FALSE_POSITIVE\"").doesNotContain("TRUE_POSITIVE");
	}

	@Test
	void refusesAnAnswerOfTheModelThatIsNotAVerdict() throws Exception {
		addProvider("http://127.0.0.1:9/v1");
		for (var bad : new AgentRuntime.TriageAnswer[] { new AgentRuntime.TriageAnswer("safe", 90, "r", "snippet", 1),
				new AgentRuntime.TriageAnswer("true_positive", 150, "r", "snippet", 1),
				new AgentRuntime.TriageAnswer("true_positive", null, "r", "snippet", 1),
				new AgentRuntime.TriageAnswer("true_positive", 90, "  ", "snippet", 1),
				new AgentRuntime.TriageAnswer(null, 90, "r", "snippet", 1) }) {
			agent.answer = bad;

			HttpResponse<String> response = send("POST", "/api/findings/" + findingId + "/triage", null);

			assertThat(response.statusCode()).as("answer %s", bad).isEqualTo(502);
			assertThat(response.body()).contains("\"code\":\"bad_model_output\"");
		}
		assertThat(send("GET", "/api/scans/" + scanId + "/triage", null).body()).isEqualTo("[]");
	}

	@Test
	void cutsAReasonThatIsTooLong() throws Exception {
		addProvider("http://127.0.0.1:9/v1");
		agent.answer = new AgentRuntime.TriageAnswer("needs_review", 40, "x".repeat(3000), "file", 10);

		send("POST", "/api/findings/" + findingId + "/triage", null);

		assertThat(jdbc.queryForObject("select length(reason) from triage_result", Integer.class)).isEqualTo(1000);
	}

	@Test
	void passesOnTheErrorCodeOfTheAgentRuntime() throws Exception {
		addProvider("http://127.0.0.1:9/v1");
		agent.failure = "provider_rate_limited";

		HttpResponse<String> response = send("POST", "/api/findings/" + findingId + "/triage", null);

		assertThat(response.statusCode()).isEqualTo(502);
		assertThat(response.body()).contains("\"code\":\"provider_rate_limited\"");
	}

	@Test
	void answersNotFoundForAnUnknownFinding() throws Exception {
		addProvider("http://127.0.0.1:9/v1");

		assertThat(send("POST", "/api/findings/" + UUID.randomUUID() + "/triage", null).statusCode()).isEqualTo(404);
	}

	@Test
	void deletesTheVerdictWithItsScan() throws Exception {
		addProvider("http://127.0.0.1:9/v1");
		send("POST", "/api/findings/" + findingId + "/triage", null);

		send("DELETE", "/api/scans/" + scanId, null);

		assertThat(jdbc.queryForObject("select count(*) from triage_result", Integer.class)).isZero();
	}

	@Test
	void letsTheAgentRuntimeCallTheProviderThroughTheGatewayWithItsSessionToken() throws Exception {
		String answer = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"from the model\"}}]}";
		try (var provider = new LocalProvider(200, answer)) {
			addProvider(provider.baseUrl() + "/v1");
			agent.gatewayPort = port;

			send("POST", "/api/findings/" + findingId + "/triage", null);

			assertThat(agent.gatewayResponse.statusCode()).isEqualTo(200);
			assertThat(agent.gatewayResponse.body()).isEqualTo("{\"text\":\"from the model\"}");
			// The gateway added the key; the agent runtime never had it.
			assertThat(provider.authorization).isEqualTo("Bearer " + KEY);
		}
		// The audit trail names the agent runtime as the caller, and the triage itself.
		assertThat(jdbc.queryForList("select actor_name from audit_event where action = 'llm.call'", String.class))
			.isNotEmpty()
			.containsOnly("agent-runtime");
		assertThat(jdbc.queryForList("select details from audit_event where action in ('llm.call', 'triage.done')",
				String.class))
			.isNotEmpty()
			.allSatisfy((details) -> assertThat(details).doesNotContain(KEY, "system", "prompt"));
	}

	@Test
	void logsEveryStepOfATriageInOrderWithoutThePromptOrTheKey() throws Exception {
		String answer = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"from the model\"}}]}";
		try (var provider = new LocalProvider(200, answer)) {
			addProvider(provider.baseUrl() + "/v1");
			agent.gatewayPort = port;

			send("POST", "/api/findings/" + findingId + "/triage", null);
		}

		String log = send("GET", "/api/scans/" + scanId + "/activity", null).body();
		assertThat(codes(log)).containsExactly("import.parsed", "import.no_source", "triage.started", "llm.call",
				"llm.answer", "triage.context", "triage.verdict");
		assertThat(log).contains("\"provider\":\"Test\"", "\"model\":\"test-model\"", "\"kind\":\"method\"",
				"\"verdict\":\"TRUE_POSITIVE\"", "\"rule\":\"java.sqli\"",
				"\"location\":\"src/UserRepository.java:88\"", "\"findingId\":\"" + findingId + "\"");
		assertThat(log).doesNotContain(KEY).doesNotContain("from the model").doesNotContain("\"system\"");
	}

	@Test
	void logsWhyATriageFailed() throws Exception {
		send("POST", "/api/findings/" + findingId + "/triage", null);

		String log = send("GET", "/api/scans/" + scanId + "/activity", null).body();
		assertThat(codes(log)).endsWith("triage.started", "triage.failed");
		assertThat(log).contains("\"level\":\"ERROR\"", "\"reason\":\"no_provider\"");
	}

	@Test
	void givesOnlyTheEventsAfterTheLastOneTheConsoleHas() throws Exception {
		String all = send("GET", "/api/scans/" + scanId + "/activity", null).body();
		Matcher ids = Pattern.compile("\"id\":(\\d+)").matcher(all);
		long last = 0;
		while (ids.find()) {
			last = Long.parseLong(ids.group(1));
		}

		send("POST", "/api/findings/" + findingId + "/triage", null);

		String fresh = send("GET", "/api/scans/" + scanId + "/activity?after=" + last, null).body();
		assertThat(codes(fresh)).containsExactly("triage.started", "triage.failed");
		assertThat(send("GET", "/api/scans/" + UUID.randomUUID() + "/activity", null).body()).isEqualTo("[]");
	}

	private static java.util.List<String> codes(String json) {
		Matcher matcher = Pattern.compile("\"code\":\"([a-z_.]+)\"").matcher(json);
		java.util.List<String> codes = new java.util.ArrayList<>();
		while (matcher.find()) {
			codes.add(matcher.group(1));
		}
		return codes;
	}

	@Test
	void metersTheTokensOfEachCallAsTheProviderCountedThem() throws Exception {
		String answer = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"ok\"}}],"
				+ "\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":30}}";
		try (var provider = new LocalProvider(200, answer)) {
			addProvider(provider.baseUrl() + "/v1");
			agent.gatewayPort = port;
			long before = usedTokens();

			send("POST", "/api/findings/" + findingId + "/triage", null);
		}

		var row = jdbc.queryForMap("select input_tokens, output_tokens, estimated, model, finding_id::text as finding "
				+ "from llm_usage order by id desc limit 1");
		assertThat(row).containsEntry("input_tokens", 120L)
			.containsEntry("output_tokens", 30L)
			.containsEntry("estimated", false)
			.containsEntry("model", "test-model")
			.containsEntry("finding", findingId);
		String usage = send("GET", "/api/usage", null).body();
		assertThat(usage).contains("\"limit\":2000000", "\"model\":\"test-model\"", "\"inputTokens\":", "\"calls\":");
	}

	@Test
	void estimatesTheTokensWhenTheProviderSendsNoCounts() throws Exception {
		String answer = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"12345678\"}}]}";
		try (var provider = new LocalProvider(200, answer)) {
			addProvider(provider.baseUrl() + "/v1");
			agent.gatewayPort = port;

			send("POST", "/api/findings/" + findingId + "/triage", null);
		}

		var row = jdbc.queryForMap("select output_tokens, estimated from llm_usage order by id desc limit 1");
		assertThat(row).containsEntry("output_tokens", 2L).containsEntry("estimated", true);
	}

	@Test
	void refusesATriageAtOnceWhenTheMonthlyLimitIsUsed() throws Exception {
		try (var provider = new LocalProvider(200, "{}")) {
			addProvider(provider.baseUrl() + "/v1");
			jdbc.update("update organisation set monthly_token_limit = 0 where id = ?", session().organisationId());

			HttpResponse<String> response = send("POST", "/api/findings/" + findingId + "/triage", null);

			assertThat(response.statusCode()).isEqualTo(429);
			assertThat(response.body()).contains("\"code\":\"budget_exceeded\"");
			assertThat(agent.lastRequest).isNull();
			assertThat(provider.authorization).isNull();
		}
	}

	@Test
	void refusesAGatewayCallThatCouldPassTheLimitBeforeCallingTheProvider() throws Exception {
		try (var provider = new LocalProvider(200, "{}")) {
			addProvider(provider.baseUrl() + "/v1");
			// Enough for the triage to start, not for a call of up to 64 output tokens.
			jdbc.update("update organisation set monthly_token_limit = ? where id = ?", usedTokens() + 50,
					session().organisationId());
			agent.gatewayPort = port;

			send("POST", "/api/findings/" + findingId + "/triage", null);

			assertThat(agent.gatewayResponse.statusCode()).isEqualTo(429);
			assertThat(agent.gatewayResponse.body()).contains("\"code\":\"budget_exceeded\"");
			// The provider was never called: no key left the platform.
			assertThat(provider.authorization).isNull();
		}
		assertThat(jdbc.queryForList("select action from audit_event where action = 'llm.refused'", String.class))
			.isNotEmpty();
	}

	private long usedTokens() {
		Long used = jdbc.queryForObject("select coalesce(sum(input_tokens + output_tokens), 0) from llm_usage",
				Long.class);
		return used == null ? 0 : used;
	}

	@Test
	void refusesAGatewayCallWithoutAValidSessionToken() throws Exception {
		for (String token : new String[] { null, "", "made-up-token" }) {
			HttpResponse<String> response = callGateway(port, token);

			assertThat(response.statusCode()).as("token %s", token).isEqualTo(401);
			assertThat(response.body()).contains("\"code\":\"invalid_session\"");
		}
	}

	private void addProvider(String baseUrl) throws Exception {
		HttpResponse<String> response = send("POST", "/api/settings/llm-providers",
				"{\"name\":\"Test\",\"kind\":\"OPENAI_COMPATIBLE\",\"baseUrl\":\"" + baseUrl
						+ "\",\"model\":\"test-model\",\"apiKey\":\"" + KEY + "\"}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
	}

	static HttpResponse<String> callGateway(int port, String token) {
		HttpRequest.Builder request = HttpRequest
			.newBuilder(URI.create("http://127.0.0.1:" + port + "/internal/llm/complete"))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("{\"system\":\"s\",\"user\":\"u\",\"maxOutputTokens\":64}"));
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		try {
			return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
		}
		catch (IOException | InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String id(String json) {
		Matcher matcher = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(json);
		assertThat(matcher.find()).as("an id in %s", json).isTrue();
		return matcher.group(1);
	}

	private HttpResponse<String> send(String method, String path, String json) throws IOException, InterruptedException {
		HttpRequest.Builder request = session().request(path)
			.method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
		if (json != null) {
			request.header("Content-Type", "application/json");
		}
		return session().send(request);
	}

	/** Logged in through Keycloak as the usual test account. */
	private TestSession session() {
		return TestSession.owner(port);
	}



	/** A local server that plays an OpenAI-compatible provider. */
	static class LocalProvider implements AutoCloseable {

		private final com.sun.net.httpserver.HttpServer server;

		volatile String authorization;

		LocalProvider(int status, String json) throws IOException {
			server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
			server.createContext("/v1/chat/completions", (exchange) -> {
				authorization = exchange.getRequestHeaders().getFirst("Authorization");
				exchange.getRequestBody().readAllBytes();
				byte[] body = json.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(status, body.length);
				try (var out = exchange.getResponseBody()) {
					out.write(body);
				}
			});
			server.start();
		}

		String baseUrl() {
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}

		@Override
		public void close() {
			server.stop(0);
		}
	}
}
