package io.github.ncibioussama.triagewarden.llmgateway;

import java.time.Duration;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.NotFoundException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;

import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;

/** Calls the Claude API with the official Anthropic SDK. */
@Component
class AnthropicClaudeClient {

	/**
	 * Room for the answer. On recent Claude models this also covers the
	 * thinking the model does before it answers, so it must not be small.
	 */
	static final long MAX_TOKENS = 16000L;

	private final Duration timeout;

	private final int maxRetries;

	AnthropicClaudeClient() {
		this(Duration.ofSeconds(90), 1);
	}

	AnthropicClaudeClient(Duration timeout, int maxRetries) {
		this.timeout = timeout;
		this.maxRetries = maxRetries;
	}

	Completion complete(LlmProviderAccess provider, String system, String user) {
		// A client per call: the key belongs to the provider chosen in Settings
		// and must not outlive the call.
		AnthropicClient client = AnthropicOkHttpClient.builder()
			.apiKey(provider.apiKey() == null ? "" : provider.apiKey())
			.baseUrl(provider.baseUrl())
			.timeout(timeout)
			.maxRetries(maxRetries)
			.build();
		try {
			MessageCreateParams params = MessageCreateParams.builder()
				.model(provider.model())
				.maxTokens(MAX_TOKENS)
				.system(system)
				.addUserMessage(user)
				.build();
			Message message = client.messages().create(params);
			// The model can decline a request. The answer is then not usable.
			if (message.stopReason().map(StopReason.REFUSAL::equals).orElse(false)) {
				throw new LlmException("provider_refused");
			}
			String text = message.content()
				.stream()
				.flatMap((block) -> block.text().stream())
				.map((block) -> block.text())
				.collect(Collectors.joining());
			if (text.isBlank()) {
				throw new LlmException("provider_error");
			}
			// Claude always sends its counts.
			return new Completion(text, message.usage().inputTokens(), message.usage().outputTokens(), false);
		}
		catch (UnauthorizedException | PermissionDeniedException ex) {
			throw new LlmException("provider_unauthorized");
		}
		catch (NotFoundException ex) {
			throw new LlmException("provider_model_not_found");
		}
		catch (RateLimitException ex) {
			throw new LlmException("provider_rate_limited");
		}
		catch (AnthropicServiceException ex) {
			throw new LlmException("provider_error");
		}
		catch (AnthropicIoException ex) {
			throw new LlmException("provider_unreachable");
		}
		finally {
			client.close();
		}
	}
}
