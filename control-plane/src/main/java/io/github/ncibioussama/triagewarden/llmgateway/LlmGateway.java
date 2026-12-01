package io.github.ncibioussama.triagewarden.llmgateway;

import java.util.UUID;

/** What other modules can ask the gateway. */
public interface LlmGateway {

	/**
	 * Opens a session for one job and returns its token. The agent runtime
	 * presents this token with each call it asks for. The token is not an API
	 * key: it expires after a few minutes and allows only a few calls, all to
	 * the given provider.
	 */
	String openSession(UUID providerId);
}
