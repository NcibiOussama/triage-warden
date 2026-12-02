package io.github.ncibioussama.triagewarden.identity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Who is logged in. The console asks this first, to know what to show. */
@RestController
class MeController {

	record Me(String username, String name, String email) {
	}

	@GetMapping("/api/me")
	Me me(@AuthenticationPrincipal OidcUser user) {
		String name = user.getFullName() != null ? user.getFullName() : user.getPreferredUsername();
		return new Me(user.getPreferredUsername(), name, user.getEmail());
	}
}
