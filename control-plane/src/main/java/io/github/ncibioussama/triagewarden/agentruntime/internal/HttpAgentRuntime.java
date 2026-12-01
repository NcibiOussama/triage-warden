package io.github.ncibioussama.triagewarden.agentruntime.internal;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntimeHealth;

@Component
class HttpAgentRuntime implements AgentRuntime {

	private static final Duration HEALTH_TIMEOUT = Duration.ofSeconds(2);

	/** A triage waits for an LLM, which can be slow. */
	private static final Duration TRIAGE_TIMEOUT = Duration.ofSeconds(120);

	private final RestClient health;

	private final RestClient triage;

	@Autowired
	HttpAgentRuntime(@Value("${triagewarden.agent-runtime.base-url}") URI baseUrl) {
		this(baseUrl, TRIAGE_TIMEOUT);
	}

	HttpAgentRuntime(URI baseUrl, Duration triageTimeout) {
		this.health = client(baseUrl, HEALTH_TIMEOUT);
		this.triage = client(baseUrl, triageTimeout);
	}

	private static RestClient client(URI baseUrl, Duration readTimeout) {
		var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(HEALTH_TIMEOUT).build());
		factory.setReadTimeout(readTimeout);
		return RestClient.builder().baseUrl(baseUrl.toString()).requestFactory(factory).build();
	}

	@Override
	public AgentRuntimeHealth health() {
		try {
			HealthBody body = health.get().uri("/health").retrieve().body(HealthBody.class);
			if (body == null || !"ok".equals(body.status())) {
				return AgentRuntimeHealth.unreachable();
			}
			return new AgentRuntimeHealth(true, body.version());
		}
		catch (RestClientException ex) {
			return AgentRuntimeHealth.unreachable();
		}
	}

	@Override
	public TriageAnswer triage(TriageRequest request) {
		try {
			TriageAnswer answer = triage.post()
				.uri("/triage")
				.contentType(MediaType.APPLICATION_JSON)
				.body(request)
				.retrieve()
				.body(TriageAnswer.class);
			if (answer == null) {
				throw new AgentRuntimeException("agent_error");
			}
			return answer;
		}
		catch (RestClientResponseException ex) {
			ErrorBody error = null;
			try {
				error = ex.getResponseBodyAs(ErrorBody.class);
			}
			catch (RuntimeException unreadable) {
				// Not our error format: fall back to a general code below.
			}
			throw new AgentRuntimeException(safeCode(error == null ? null : error.code()));
		}
		catch (RestClientException ex) {
			throw new AgentRuntimeException("agent_unreachable");
		}
	}

	/** A code is a few lowercase words. Anything else is replaced. */
	private static String safeCode(String code) {
		return code != null && code.matches("[a-z_]{1,60}") ? code : "agent_error";
	}

	record HealthBody(String status, String version) {
	}

	record ErrorBody(String code) {
	}
}
