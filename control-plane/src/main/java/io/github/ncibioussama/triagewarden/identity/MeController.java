package io.github.ncibioussama.triagewarden.identity;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.ncibioussama.triagewarden.organisation.CurrentMember;
import io.github.ncibioussama.triagewarden.organisation.Organisations;
import io.github.ncibioussama.triagewarden.organisation.PlatformAdmin;
import io.github.ncibioussama.triagewarden.organisation.Organisations.Summary;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Who is logged in, in which organisation, with which role. The console asks
 * this first, to know what to show. "organisation" is null when the user has
 * none yet: the console then offers to create one.
 */
@RestController
class MeController {

	record Me(String username, String name, String email, Summary organisation, List<Summary> organisations,
			boolean platformAdmin) {
	}

	private final Organisations organisations;

	MeController(Organisations organisations) {
		this.organisations = organisations;
	}

	@GetMapping("/api/me")
	Me me(@AuthenticationPrincipal OidcUser user, Authentication authentication, HttpServletRequest request) {
		String name = user.getFullName() != null ? user.getFullName() : user.getPreferredUsername();
		List<Summary> mine = organisations.of(user);
		Summary current = null;
		if (request.getAttribute(CurrentMember.ATTRIBUTE) instanceof CurrentMember member) {
			current = mine.stream().filter((summary) -> summary.id().equals(member.organisationId())).findFirst()
				.orElse(null);
		}
		boolean platformAdmin = authentication.getAuthorities()
			.stream()
			.anyMatch((authority) -> PlatformAdmin.AUTHORITY.equals(authority.getAuthority()));
		return new Me(user.getPreferredUsername(), name, user.getEmail(), current, mine, platformAdmin);
	}
}
