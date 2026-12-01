package io.github.ncibioussama.triagewarden.llmgateway;

/**
 * A call to a provider failed. The code is short and stable, so the console
 * can translate it. It never contains the answer or the key of the provider.
 */
class LlmException extends RuntimeException {

	LlmException(String code) {
		super(code);
	}

	String code() {
		return getMessage();
	}
}
