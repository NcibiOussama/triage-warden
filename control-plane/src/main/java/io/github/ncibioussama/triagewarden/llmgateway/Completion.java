package io.github.ncibioussama.triagewarden.llmgateway;

/**
 * The answer of a provider, with what it cost in tokens. "estimated" is true
 * when the provider did not send its counts and they were guessed from the
 * length of the text (about 4 characters per token).
 */
record Completion(String text, long inputTokens, long outputTokens, boolean estimated) {

	/** A rough count, used only when the provider sends none. */
	static long estimateTokens(String... texts) {
		long characters = 0;
		for (String text : texts) {
			characters += text == null ? 0 : text.length();
		}
		return (characters + 3) / 4;
	}
}
