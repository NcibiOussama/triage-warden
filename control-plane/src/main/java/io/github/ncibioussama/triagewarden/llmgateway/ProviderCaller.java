package io.github.ncibioussama.triagewarden.llmgateway;

import org.springframework.stereotype.Component;

import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;

/** Sends one prompt to a provider and returns its answer and its token counts. */
interface ProviderCaller {

	/** @throws LlmException when the provider cannot or will not answer */
	Completion complete(LlmProviderAccess provider, String system, String user, int maxOutputTokens);

	/** The most output tokens a call may use: what a budget check must count. */
	static int maxOutputTokens(LlmProviderAccess provider, int requested) {
		return switch (provider.kind()) {
			case OPENAI_COMPATIBLE -> requested;
			case ANTHROPIC -> (int) AnthropicClaudeClient.MAX_TOKENS;
		};
	}

	/** Picks the right client for the kind of provider. */
	@Component
	class Routing implements ProviderCaller {

		private final OpenAiCompatibleClient openAiCompatible;

		private final AnthropicClaudeClient anthropic;

		Routing(OpenAiCompatibleClient openAiCompatible, AnthropicClaudeClient anthropic) {
			this.openAiCompatible = openAiCompatible;
			this.anthropic = anthropic;
		}

		@Override
		public Completion complete(LlmProviderAccess provider, String system, String user, int maxOutputTokens) {
			return switch (provider.kind()) {
				case OPENAI_COMPATIBLE -> openAiCompatible.complete(provider, system, user, maxOutputTokens);
				case ANTHROPIC -> anthropic.complete(provider, system, user);
			};
		}
	}
}
