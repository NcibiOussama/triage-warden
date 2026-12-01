package io.github.ncibioussama.triagewarden.agentruntime.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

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

	private void respondOnHealth(int status, String json) {
		server.createContext("/health", exchange -> {
			byte[] body = json.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, body.length);
			try (var out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
	}
}
