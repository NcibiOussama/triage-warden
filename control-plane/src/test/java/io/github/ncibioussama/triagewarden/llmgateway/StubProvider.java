package io.github.ncibioussama.triagewarden.llmgateway;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.sun.net.httpserver.HttpServer;

import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;
import io.github.ncibioussama.triagewarden.settings.LlmProviderKind;

/** A local HTTP server that plays the role of an LLM provider in tests. */
class StubProvider implements AutoCloseable {

	private final HttpServer server;

	/** What the last request contained. */
	final Map<String, String> seen = new ConcurrentHashMap<>();

	StubProvider(String path, int status, String responseJson) throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext(path, (exchange) -> {
			seen.put("path", exchange.getRequestURI().getPath());
			seen.put("body", new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			exchange.getRequestHeaders()
				.forEach((name, values) -> seen.put("header:" + name.toLowerCase(), String.join(",", values)));
			byte[] body = responseJson.getBytes(StandardCharsets.UTF_8);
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

	LlmProviderAccess access(LlmProviderKind kind, String pathPrefix, String apiKey) {
		return new LlmProviderAccess(UUID.randomUUID(), "Stub", kind, baseUrl() + pathPrefix, "test-model", apiKey);
	}

	@Override
	public void close() {
		server.stop(0);
	}
}
