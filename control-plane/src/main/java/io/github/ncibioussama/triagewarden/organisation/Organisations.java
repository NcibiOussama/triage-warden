package io.github.ncibioussama.triagewarden.organisation;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** What other modules may ask about organisations. */
@Component
public class Organisations {

	/** One organisation of the user, with the user's role in it. */
	public record Summary(UUID id, String name, Role role, boolean suspended) {
	}

	private final OrganisationService service;

	private final OrganisationRepository organisations;

	private final long defaultMonthlyTokens;

	Organisations(OrganisationService service, OrganisationRepository organisations,
			@Value("${triagewarden.limits.monthly-tokens}") long defaultMonthlyTokens) {
		this.service = service;
		this.organisations = organisations;
		this.defaultMonthlyTokens = defaultMonthlyTokens;
	}

	/**
	 * The tokens the organisation may use per calendar month (UTC): its own
	 * limit when a platform admin set one, the default of the configuration
	 * otherwise.
	 */
	public long monthlyTokenLimit(UUID organisationId) {
		// A null limit maps to an empty Optional: the default applies.
		return organisations.findById(organisationId)
			.map(Organisation::getMonthlyTokenLimit)
			.orElse(defaultMonthlyTokens);
	}

	/**
	 * Runs the work once for each organisation, working for it (see
	 * {@link OrganisationContext}). For maintenance at startup only, never
	 * for a user's request.
	 */
	public void forEachOrganisation(Consumer<UUID> work) {
		for (Organisation organisation : organisations.findAll()) {
			try (OrganisationContext.Scope scope = OrganisationContext.enter(organisation.getId())) {
				work.accept(organisation.getId());
			}
		}
	}

	/** All organisations of the user, oldest first. */
	public List<Summary> of(OidcUser user) {
		return service.organisationsOf(user)
			.stream()
			.map((organisation) -> new Summary(organisation.id(), organisation.name(), organisation.role(),
					organisation.suspended()))
			.toList();
	}
}
