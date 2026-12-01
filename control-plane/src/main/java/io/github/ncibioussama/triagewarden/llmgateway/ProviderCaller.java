package io.github.ncibioussama.triagewarden.llmgateway;

import org.springframework.stereotype.Component;

import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;

/** Sends one prompt to a provider and returns the text of its answer. */
interface ProviderCaller {

	/** @throws LlmException when the provider cannot or will not answer */
	String complete(LlmProviderAccess provider, String system, String user, int maxOutputTokens);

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
		public String complete(LlmProviderAccess provider, String system, String user, int maxOutputTokens) {
			return switch (provider.kind()) {
				case OPENAI_COMPATIBLE -> openAiCompatible.complete(provider, system, user, maxOutputTokens);
				case ANTHROPIC -> anthropic.complete(provider, system, user);
			};
		}
	}
}
