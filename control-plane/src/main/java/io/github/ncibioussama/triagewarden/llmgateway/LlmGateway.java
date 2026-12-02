package io.github.ncibioussama.triagewarden.llmgateway;

import java.util.UUID;

/** What other modules can ask the gateway. */
public interface LlmGateway {

	/**
	 * Opens a session for one job and returns its token. The agent runtime
	 * presents this token with each call it asks for. The token is not an API
	 * key: it expires after a few minutes and allows only a few calls, all to
	 * the given provider. The gateway writes each call it makes to the activity
	 * log of the given report and finding.
	 */
	String openSession(UUID providerId, UUID scanId, UUID findingId);

	/**
	 * A session whose provider belongs to another organisation than the
	 * report: the qualification of a client's key on the platform benchmark.
	 * The key is read, the tokens are counted and the calls are audited in
	 * the provider's organisation; the activity goes to the report's.
	 */
	String openSession(UUID providerOrganisationId, UUID providerId, UUID scanId, UUID findingId);

	/** Tokens the current organisation may still use this month; zero or less: none. */
	long tokensLeftThisMonth();
}
