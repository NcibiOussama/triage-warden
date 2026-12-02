package io.github.ncibioussama.triagewarden.organisation;

import java.util.Optional;
import java.util.UUID;

/**
 * The organisation the current thread works for. Every database connection
 * the application takes passes it to PostgreSQL (see
 * {@link OrganisationDataSource}), and row-level security keeps every query
 * inside it.
 *
 * Set by {@link OrganisationAccessFilter} for a user's request, and by the
 * LLM gateway for a call of the agent runtime. Nothing set: queries on client
 * data see no row.
 */
public final class OrganisationContext {

	private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

	private OrganisationContext() {
	}

	public static Optional<UUID> current() {
		return Optional.ofNullable(CURRENT.get());
	}

	/**
	 * Works for this organisation until the scope is closed; then the thread
	 * goes back to what it had before. Use it with try-with-resources.
	 */
	public static Scope enter(UUID organisationId) {
		UUID previous = CURRENT.get();
		CURRENT.set(organisationId);
		return () -> {
			if (previous == null) {
				CURRENT.remove();
			}
			else {
				CURRENT.set(previous);
			}
		};
	}

	/** An AutoCloseable that does not throw. */
	@FunctionalInterface
	public interface Scope extends AutoCloseable {

		@Override
		void close();
	}
}
