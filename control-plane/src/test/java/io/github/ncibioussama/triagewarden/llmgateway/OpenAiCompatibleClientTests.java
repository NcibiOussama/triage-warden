package io.github.ncibioussama.triagewarden.llmgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;
import io.github.ncibioussama.triagewarden.settings.LlmProviderKind;

class OpenAiCompatibleClientTests {

	private static final String ANSWER = """
			{"choices":[{"index":0,"message":{"role":"assistant","content":"the answer"},"finish_reason":"stop"}]}""";

	private final OpenAiCompatibleClient client = new OpenAiCompatibleClient(Duration.ofSeconds(2),
			Duration.ofSeconds(2));

	@Test
	void sendsThePromptAndTheKeyAndReadsTheAnswer() throws Exception {
		try (var provider = new StubProvider("/v1/chat/completions", 200, ANSWER)) {
			String text = client.complete(provider.access(LlmProviderKind.OPENAI_COMPATIBLE, "/v1", "key-123"),
					"be brief", "what is 2+2?", 256).text();

			assertThat(text).isEqualTo("the answer");
			assertThat(provider.seen.get("header:authorization")).isEqualTo("Bearer key-123");
			assertThat(provider.seen.get("body")).contains("\"model\":\"test-model\"", "\"max_tokens\":256",
					"\"role\":\"system\"", "be brief", "\"role\":\"user\"", "what is 2+2?");
		}
	}

	@Test
	void readsTheTokenCountsOfTheProvider() throws Exception {
		String answer = "{\"choices\":[{\"message\":{\"content\":\"the answer\"}}],"
				+ "\"usage\":{\"prompt_tokens\":42,\"completion_tokens\":7}}";
		try (var provider = new StubProvider("/v1/chat/completions", 200, answer)) {
			Completion completion = client.complete(provider.access(LlmProviderKind.OPENAI_COMPATIBLE, "/v1", "k"),
					"s", "u", 16);

			assertThat(completion).isEqualTo(new Completion("the answer", 42, 7, false));
		}
	}

	@Test
	void estimatesTheTokensWhenTheProviderSendsNone() throws Exception {
		try (var provider = new StubProvider("/v1/chat/completions", 200, ANSWER)) {
			Completion completion = client.complete(provider.access(LlmProviderKind.OPENAI_COMPATIBLE, "/v1", "k"),
					"12345678", "1234", 16);

			// 12 characters of prompt, 10 of answer ("the answer"): about 4 per token.
			assertThat(completion).isEqualTo(new Completion("the answer", 3, 3, true));
		}
	}

	@Test
	void sendsNoAuthorizationForAProviderWithoutKey() throws Exception {
		try (var provider = new StubProvider("/v1/chat/completions", 200, ANSWER)) {
			client.complete(provider.access(LlmProviderKind.OPENAI_COMPATIBLE, "/v1", null), "s", "u", 16);

			assertThat(provider.seen).doesNotContainKey("header:authorization");
		}
	}

	@ParameterizedTest
	@CsvSource({ "401, provider_unauthorized", "403, provider_unauthorized", "404, provider_model_not_found",
			"429, provider_rate_limited", "500, provider_error", "400, provider_error" })
	void turnsAnErrorStatusIntoACode(int status, String code) throws Exception {
		try (var provider = new StubProvider("/v1/chat/completions", status,
				"{\"error\":{\"message\":\"secret detail key-123\"}}")) {
			assertThatThrownBy(
					() -> client.complete(provider.access(LlmProviderKind.OPENAI_COMPATIBLE, "/v1", "key-123"), "s", "u", 16))
				.isInstanceOf(LlmException.class)
				.hasMessage(code);
		}
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = { "{}", "{\"choices\":[]}", "{\"choices\":[{\"message\":{\"content\":\"  \"}}]}",
					"{\"choices\":[{\"message\":{\"content\":42}}]}" })
	void refusesAnAnswerWithoutText(String body) throws Exception {
		try (var provider = new StubProvider("/v1/chat/completions", 200, body)) {
			assertThatThrownBy(
					() -> client.complete(provider.access(LlmProviderKind.OPENAI_COMPATIBLE, "/v1", "k"), "s", "u", 16))
				.isInstanceOf(LlmException.class)
				.hasMessage("provider_error");
		}
	}

	@Test
	void doesNotFollowARedirect() throws Exception {
		try (var target = new StubProvider("/v1/chat/completions", 200, ANSWER);
				var redirecting = new StubProvider("/v1/chat/completions", 307, "{}")) {
			// A 307 with no Location header is enough: the client must stop there.
			assertThatThrownBy(() -> client.complete(
					redirecting.access(LlmProviderKind.OPENAI_COMPATIBLE, "/v1", "key-123"), "s", "u", 16))
				.isInstanceOf(LlmException.class);
			assertThat(target.seen).isEmpty();
		}
	}

	@Test
	void reportsAnAddressWhereNothingListens() {
		var nowhere = new LlmProviderAccess(UUID.randomUUID(), "Gone", LlmProviderKind.OPENAI_COMPATIBLE,
				"http://127.0.0.1:1/v1", "m", "k");

		assertThatThrownBy(() -> client.complete(nowhere, "s", "u", 16)).isInstanceOf(LlmException.class)
			.hasMessage("provider_unreachable");
	}
}
