package io.github.ncibioussama.triagewarden.organisation;

import java.util.List;
import java.util.UUID;

import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

/** What other modules may ask about organisations. */
@Component
public class Organisations {

	/** One organisation of the user, with the user's role in it. */
	public record Summary(UUID id, String name, Role role) {
	}

	private final OrganisationService service;

	Organisations(OrganisationService service) {
		this.service = service;
	}

	/** All organisations of the user, oldest first. */
	public List<Summary> of(OidcUser user) {
		return service.organisationsOf(user)
			.stream()
			.map((organisation) -> new Summary(organisation.id(), organisation.name(), organisation.role()))
			.toList();
	}
}
