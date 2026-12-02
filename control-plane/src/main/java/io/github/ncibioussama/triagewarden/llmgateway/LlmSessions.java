package io.github.ncibioussama.triagewarden.llmgateway;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;

/**
 * The open sessions, kept in memory. A restart closes them all, which is
 * fine: a session lives only for the time of one job.
 */
@Component
class LlmSessions implements LlmGateway {

	static final Duration LIFETIME = Duration.ofMinutes(3);

	static final int MAX_CALLS = 4;

	private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

	private final SecureRandom random = new SecureRandom();

	private final Clock clock;

	private TokenMeter meter;

	LlmSessions() {
		this(Clock.systemUTC());
	}

	LlmSessions(Clock clock) {
		this.clock = clock;
	}

	@org.springframework.beans.factory.annotation.Autowired
	void setMeter(TokenMeter meter) {
		this.meter = meter;
	}

	@Override
	public long tokensLeftThisMonth() {
		return meter.remaining();
	}

	private record Session(SessionInfo info, Instant expiresAt, int callsLeft) {
	}

	/**
	 * What a session allows, and which report and finding it serves. The
	 * organisation is the one of the request that opened the session: the
	 * agent runtime's calls work for it, and for it only.
	 */
	record SessionInfo(UUID organisationId, UUID providerOrganisationId, UUID providerId, UUID scanId,
			UUID findingId) {
	}

	@Override
	public String openSession(UUID providerId, UUID scanId, UUID findingId) {
		return openSession(currentOrganisation(), providerId, scanId, findingId);
	}

	private static UUID currentOrganisation() {
		return OrganisationContext.current()
			.orElseThrow(() -> new IllegalStateException("A session is opened only for an organisation"));
	}

	@Override
	public String openSession(UUID providerOrganisationId, UUID providerId, UUID scanId, UUID findingId) {
		Instant now = clock.instant();
		sessions.values().removeIf((session) -> !session.expiresAt().isAfter(now));
		// 32 random bytes: impossible to guess.
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		sessions.put(token, new Session(
				new SessionInfo(currentOrganisation(), providerOrganisationId, providerId, scanId, findingId),
				now.plus(LIFETIME), MAX_CALLS));
		return token;
	}

	/**
	 * Uses one call of the session. Returns what it allows, or empty when the
	 * token is unknown, expired or has no call left.
	 */
	Optional<SessionInfo> use(String token) {
		if (token == null || token.isEmpty()) {
			return Optional.empty();
		}
		Instant now = clock.instant();
		SessionInfo[] found = new SessionInfo[1];
		// compute() runs alone for a key, so two calls cannot share the last use.
		sessions.computeIfPresent(token, (key, session) -> {
			if (!session.expiresAt().isAfter(now)) {
				return null;
			}
			found[0] = session.info();
			return session.callsLeft() == 1 ? null
					: new Session(session.info(), session.expiresAt(), session.callsLeft() - 1);
		});
		return Optional.ofNullable(found[0]);
	}
}
