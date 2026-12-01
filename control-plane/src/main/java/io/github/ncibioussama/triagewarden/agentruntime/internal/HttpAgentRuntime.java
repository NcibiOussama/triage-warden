package io.github.ncibioussama.triagewarden.agentruntime.internal;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntimeHealth;

@Component
class HttpAgentRuntime implements AgentRuntime {

	private static final Duration TIMEOUT = Duration.ofSeconds(2);

	private final RestClient client;

	HttpAgentRuntime(@Value("${triagewarden.agent-runtime.base-url}") URI baseUrl) {
		var factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
		factory.setReadTimeout(TIMEOUT);
		this.client = RestClient.builder().baseUrl(baseUrl.toString()).requestFactory(factory).build();
	}

	@Override
	public AgentRuntimeHealth health() {
		try {
			HealthBody body = client.get().uri("/health").retrieve().body(HealthBody.class);
			if (body == null || !"ok".equals(body.status())) {
				return AgentRuntimeHealth.unreachable();
			}
			return new AgentRuntimeHealth(true, body.version());
		}
		catch (RestClientException ex) {
			return AgentRuntimeHealth.unreachable();
		}
	}

	record HealthBody(String status, String version) {
	}
}
