package io.github.ncibioussama.triagewarden.organisation;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

/** What other modules may ask about organisations. */
@Component
public class Organisations {

	/** One organisation of the user, with the user's role in it. */
	public record Summary(UUID id, String name, Role role, boolean suspended) {
	}

	private final OrganisationService service;

	private final OrganisationRepository organisations;

	Organisations(OrganisationService service, OrganisationRepository organisations) {
		this.service = service;
		this.organisations = organisations;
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
