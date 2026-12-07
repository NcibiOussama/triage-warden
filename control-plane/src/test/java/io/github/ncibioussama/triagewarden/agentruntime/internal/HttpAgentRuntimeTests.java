package io.github.ncibioussama.triagewarden.agentruntime.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntimeHealth;

class HttpAgentRuntimeTests {

	private HttpServer server;

	private URI baseUrl;

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.start();
		baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
	}

	@AfterEach
	void stopServer() {
		server.stop(0);
	}

	@Test
	void readsTheVersionOfAHealthyRuntime() {
		respondOnHealth(200, "{\"status\":\"ok\",\"version\":\"0.1.0\"}");

		assertThat(new HttpAgentRuntime(baseUrl).health()).isEqualTo(new AgentRuntimeHealth(true, "0.1.0"));
	}

	@Test
	void reportsUnreachableOnAnErrorResponse() {
		respondOnHealth(500, "{}");

		assertThat(new HttpAgentRuntime(baseUrl).health()).isEqualTo(AgentRuntimeHealth.unreachable());
	}

	@Test
	void reportsUnreachableWhenNothingListens() {
		server.stop(0);

		assertThat(new HttpAgentRuntime(baseUrl).health()).isEqualTo(AgentRuntimeHealth.unreachable());
	}

	private static final AgentRuntime.TriageRequest REQUEST = new AgentRuntime.TriageRequest("session-token", "en",
			"java.sqli", "SQL built from input", "HIGH", "src/A.java", 12, 12, "String sql = a + b;",
			"class A {}", "OWASP Top 10 2025, A05 Injection", java.util.List.of("Does input reach the query?"),
			null);

	@Test
	void sendsTheFindingAndReadsTheVerdict() {
		java.util.concurrent.atomic.AtomicReference<String> body = new java.util.concurrent.atomic.AtomicReference<>();
		respond("/triage", 200, "{\"verdict\":\"true_positive\",\"confidence\":91,\"reason\":\"because\",\"contextKind\":\"file\",\"contextLines\":7}", body);

		AgentRuntime.TriageAnswer answer = new HttpAgentRuntime(baseUrl).triage(REQUEST);

		assertThat(answer).isEqualTo(new AgentRuntime.TriageAnswer("true_positive", 91, "because", "file", 7));
		assertThat(body.get()).contains("\"sessionToken\":\"session-token\"", "\"ruleId\":\"java.sqli\"",
				"\"startLine\":12", "\"language\":\"en\"");
	}

	@Test
	void passesOnTheErrorCodeOfTheRuntime() {
		respond("/triage", 502, "{\"code\":\"provider_rate_limited\"}", null);

		assertThatThrownBy(() -> new HttpAgentRuntime(baseUrl).triage(REQUEST))
			.isInstanceOf(AgentRuntime.AgentRuntimeException.class)
			.hasMessage("provider_rate_limited");
	}

	@Test
	void replacesAnErrorCodeThatDoesNotLookLikeOne() {
		respond("/triage", 500, "{\"code\":\"<script>alert(1)</script>\"}", null);

		assertThatThrownBy(() -> new HttpAgentRuntime(baseUrl).triage(REQUEST))
			.isInstanceOf(AgentRuntime.AgentRuntimeException.class)
			.hasMessage("agent_error");
	}

	@Test
	void reportsAnUnreachableRuntimeOnTriage() {
		server.stop(0);

		assertThatThrownBy(() -> new HttpAgentRuntime(baseUrl).triage(REQUEST))
			.isInstanceOf(AgentRuntime.AgentRuntimeException.class)
			.hasMessage("agent_unreachable");
	}

	private void respondOnHealth(int status, String json) {
		respond("/health", status, json, null);
	}

	private void respond(String path, int status, String json,
			java.util.concurrent.atomic.AtomicReference<String> requestBody) {
		server.createContext(path, exchange -> {
			if (requestBody != null) {
				requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			}
			byte[] body = json.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, body.length);
			try (var out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
	}
}
