package io.github.ncibioussama.triagewarden.llmgateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class LlmSessionsTests {

	private final MovableClock clock = new MovableClock();

	private final LlmSessions sessions = new LlmSessions(clock);

	private final UUID provider = UUID.randomUUID();

	@Test
	void givesTheProviderOfAnOpenSession() {
		String token = sessions.openSession(provider);

		assertThat(sessions.use(token)).contains(provider);
	}

	@Test
	void givesADifferentLongTokenEachTime() {
		String first = sessions.openSession(provider);
		String second = sessions.openSession(provider);

		assertThat(first).isNotEqualTo(second).hasSizeGreaterThanOrEqualTo(43);
	}

	@Test
	void refusesAnUnknownOrMissingToken() {
		sessions.openSession(provider);

		assertThat(sessions.use("not-a-token")).isEmpty();
		assertThat(sessions.use("")).isEmpty();
		assertThat(sessions.use(null)).isEmpty();
	}

	@Test
	void allowsOnlyAFewCalls() {
		String token = sessions.openSession(provider);

		for (int call = 0; call < LlmSessions.MAX_CALLS; call++) {
			assertThat(sessions.use(token)).contains(provider);
		}
		assertThat(sessions.use(token)).isEmpty();
	}

	@Test
	void expires() {
		String token = sessions.openSession(provider);

		clock.advance(LlmSessions.LIFETIME.minusSeconds(1));
		assertThat(sessions.use(token)).contains(provider);

		clock.advance(Duration.ofSeconds(1));
		assertThat(sessions.use(token)).isEmpty();
	}

	static class MovableClock extends Clock {

		private Instant now = Instant.parse("2026-12-01T10:00:00Z");

		void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneId.of("UTC");
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	}
}
