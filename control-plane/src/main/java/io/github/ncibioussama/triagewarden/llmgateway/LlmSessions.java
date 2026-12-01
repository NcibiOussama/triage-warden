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

	LlmSessions() {
		this(Clock.systemUTC());
	}

	LlmSessions(Clock clock) {
		this.clock = clock;
	}

	private record Session(UUID providerId, Instant expiresAt, int callsLeft) {
	}

	@Override
	public String openSession(UUID providerId) {
		Instant now = clock.instant();
		sessions.values().removeIf((session) -> !session.expiresAt().isAfter(now));
		// 32 random bytes: impossible to guess.
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		sessions.put(token, new Session(providerId, now.plus(LIFETIME), MAX_CALLS));
		return token;
	}

	/**
	 * Uses one call of the session. Returns its provider, or empty when the
	 * token is unknown, expired or has no call left.
	 */
	Optional<UUID> use(String token) {
		if (token == null || token.isEmpty()) {
			return Optional.empty();
		}
		Instant now = clock.instant();
		UUID[] provider = new UUID[1];
		// compute() runs alone for a key, so two calls cannot share the last use.
		sessions.computeIfPresent(token, (key, session) -> {
			if (!session.expiresAt().isAfter(now)) {
				return null;
			}
			provider[0] = session.providerId();
			return session.callsLeft() == 1 ? null
					: new Session(session.providerId(), session.expiresAt(), session.callsLeft() - 1);
		});
		return Optional.ofNullable(provider[0]);
	}
}
