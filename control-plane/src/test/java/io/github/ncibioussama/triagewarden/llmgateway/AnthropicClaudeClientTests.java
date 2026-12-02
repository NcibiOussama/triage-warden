package io.github.ncibioussama.triagewarden.llmgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.ncibioussama.triagewarden.settings.LlmProviderKind;

/** Runs the real Anthropic SDK against a local server that answers like the Claude API. */
class AnthropicClaudeClientTests {

	private static final String ERROR = "{\"type\":\"error\",\"error\":{\"type\":\"some_error\",\"message\":\"detail\"}}";

	/** No retry, so an error status answers at once. */
	private final AnthropicClaudeClient client = new AnthropicClaudeClient(Duration.ofSeconds(5), 0);

	private static String message(String stopReason, String contentJson) {
		return """
				{"id":"msg_test","type":"message","role":"assistant","model":"test-model","content":%s,
				 "stop_reason":"%s","stop_sequence":null,"usage":{"input_tokens":10,"output_tokens":5}}"""
			.formatted(contentJson, stopReason);
	}

	@Test
	void readsTheTokenCountsOfClaude() throws Exception {
		try (var provider = new StubProvider("/v1/messages", 200, message("end_turn",
				"[{\"type\":\"text\",\"text\":\"the answer\"}]"))) {
			assertThat(client.complete(provider.access(LlmProviderKind.ANTHROPIC, "", "k"), "s", "u"))
				.isEqualTo(new Completion("the answer", 10, 5, false));
		}
	}

	@Test
	void sendsThePromptAndTheKeyAndReadsTheText() throws Exception {
		String answer = message("end_turn",
				"[{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"s\"},{\"type\":\"text\",\"text\":\"the answer\"}]");
		try (var provider = new StubProvider("/v1/messages", 200, answer)) {
			String text = client.complete(provider.access(LlmProviderKind.ANTHROPIC, "", "sk-test-key"), "be brief",
					"what is 2+2?").text();

			assertThat(text).isEqualTo("the answer");
			// The SDK chooses the header for the key; what matters is that it is sent.
			assertThat(provider.seen.getOrDefault("header:x-api-key", "")
					+ provider.seen.getOrDefault("header:authorization", ""))
				.contains("sk-test-key");
			assertThat(provider.seen.get("header:anthropic-version")).isNotBlank();
			assertThat(provider.seen.get("body")).contains("\"model\":\"test-model\"", "be brief", "what is 2+2?",
					"\"max_tokens\":16000");
		}
	}

	@Test
	void reportsARefusalOfTheModel() throws Exception {
		try (var provider = new StubProvider("/v1/messages", 200, message("refusal", "[]"))) {
			assertThatThrownBy(() -> client.complete(provider.access(LlmProviderKind.ANTHROPIC, "", "k"), "s", "u"))
				.isInstanceOf(LlmException.class)
				.hasMessage("provider_refused");
		}
	}

	@Test
	void refusesAnAnswerWithoutText() throws Exception {
		try (var provider = new StubProvider("/v1/messages", 200, message("end_turn", "[]"))) {
			assertThatThrownBy(() -> client.complete(provider.access(LlmProviderKind.ANTHROPIC, "", "k"), "s", "u"))
				.isInstanceOf(LlmException.class)
				.hasMessage("provider_error");
		}
	}

	@ParameterizedTest
	@CsvSource({ "401, provider_unauthorized", "403, provider_unauthorized", "404, provider_model_not_found",
			"429, provider_rate_limited", "400, provider_error", "500, provider_error" })
	void turnsAnErrorStatusIntoACode(int status, String code) throws Exception {
		try (var provider = new StubProvider("/v1/messages", status, ERROR)) {
			assertThatThrownBy(() -> client.complete(provider.access(LlmProviderKind.ANTHROPIC, "", "k"), "s", "u"))
				.isInstanceOf(LlmException.class)
				.hasMessage(code);
		}
	}
}
