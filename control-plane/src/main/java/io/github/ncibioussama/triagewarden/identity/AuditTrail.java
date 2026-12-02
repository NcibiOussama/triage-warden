package io.github.ncibioussama.triagewarden.identity;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.stereotype.Component;

import io.github.ncibioussama.triagewarden.organisation.AuditLog;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.organisation.Organisations;

/**
 * Logins and logouts in the audit trail. One login opens every organisation
 * of the user, so it is recorded in each of them. A failure to record never
 * blocks a login or a logout: it is logged instead.
 *
 * Wrong passwords happen at Keycloak, not here: they are in its own events.
 */
@Component
class AuditTrail {

	private static final Logger LOG = LoggerFactory.getLogger(AuditTrail.class);

	private final Organisations organisations;

	private final AuditLog audit;

	AuditTrail(Organisations organisations, AuditLog audit) {
		this.organisations = organisations;
		this.audit = audit;
	}

	/** Records the login, then goes to the console's home page. */
	AuthenticationSuccessHandler afterLogin() {
		SimpleUrlAuthenticationSuccessHandler home = new SimpleUrlAuthenticationSuccessHandler("/");
		home.setAlwaysUseDefaultTargetUrl(true);
		return (request, response, authentication) -> {
			recordInEach(authentication, "auth.login");
			home.onAuthenticationSuccess(request, response, authentication);
		};
	}

	LogoutHandler onLogout() {
		return (request, response, authentication) -> recordInEach(authentication, "auth.logout");
	}

	private void recordInEach(Authentication authentication, String action) {
		if (authentication == null || !(authentication.getPrincipal() instanceof OidcUser user)) {
			return;
		}
		try {
			for (Organisations.Summary organisation : organisations.of(user)) {
				try (OrganisationContext.Scope scope = OrganisationContext.enter(organisation.id())) {
					audit.record(authentication, action, null, Map.of());
				}
			}
		}
		catch (RuntimeException ex) {
			LOG.warn("Could not record {} in the audit trail", action, ex);
		}
	}
}
