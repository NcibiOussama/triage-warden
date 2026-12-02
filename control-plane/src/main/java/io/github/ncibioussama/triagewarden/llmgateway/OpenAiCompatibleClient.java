package io.github.ncibioussama.triagewarden.llmgateway;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;
import tools.jackson.databind.JsonNode;

/**
 * Calls a provider that speaks the "chat completions" format first defined by
 * OpenAI: Groq, OpenRouter, Gemini, Hugging Face, Ollama and many others.
 */
@Component
class OpenAiCompatibleClient {

	private static final Logger LOG = LoggerFactory.getLogger(OpenAiCompatibleClient.class);

	private final RestClient http;

	OpenAiCompatibleClient() {
		this(Duration.ofSeconds(10), Duration.ofSeconds(90));
	}

	OpenAiCompatibleClient(Duration connectTimeout, Duration readTimeout) {
		// The JDK client does not follow redirects unless asked to. Keep it so:
		// a redirect could send the request, and the key, to another address.
		var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
			.connectTimeout(connectTimeout)
			.followRedirects(HttpClient.Redirect.NEVER)
			.build());
		factory.setReadTimeout(readTimeout);
		this.http = RestClient.builder().requestFactory(factory).build();
	}

	Completion complete(LlmProviderAccess provider, String system, String user, int maxOutputTokens) {
		Map<String, Object> body = Map.of("model", provider.model(), "temperature", 0, "max_tokens", maxOutputTokens,
				"messages", List.of(Map.of("role", "system", "content", system), Map.of("role", "user", "content", user)));
		JsonNode answer;
		try {
			answer = http.post().uri(provider.baseUrl() + "/chat/completions").headers((headers) -> {
				if (provider.apiKey() != null) {
					headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + provider.apiKey());
				}
			}).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class);
		}
		catch (RestClientResponseException ex) {
			throw new LlmException(codeFor(ex.getStatusCode()));
		}
		catch (RestClientException ex) {
			// No answer at all: wrong address, network problem or timeout. Log the
			// kind of error and its cause, never the request: it holds the key.
			Throwable cause = ex.getMostSpecificCause();
			LOG.warn("Provider {} did not answer: {}: {}", provider.name(), cause.getClass().getName(),
					cause.getMessage());
			throw new LlmException("provider_unreachable");
		}
		JsonNode content = answer == null ? null : answer.path("choices").path(0).path("message").path("content");
		if (content == null || !content.isString() || content.stringValue().isBlank()) {
			throw new LlmException("provider_error");
		}
		String text = content.stringValue();
		// The counts of the provider when it sends them ("usage"), a guess otherwise.
		JsonNode usage = answer.path("usage");
		if (usage.path("prompt_tokens").isIntegralNumber() && usage.path("completion_tokens").isIntegralNumber()) {
			return new Completion(text, usage.path("prompt_tokens").longValue(),
					usage.path("completion_tokens").longValue(), false);
		}
		return new Completion(text, Completion.estimateTokens(system, user), Completion.estimateTokens(text), true);
	}

	private static String codeFor(HttpStatusCode status) {
		return switch (status.value()) {
			case 401, 403 -> "provider_unauthorized";
			case 404 -> "provider_model_not_found";
			case 429 -> "provider_rate_limited";
			default -> "provider_error";
		};
	}
}
