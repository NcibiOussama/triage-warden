package io.github.ncibioussama.triagewarden.identity;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import io.github.ncibioussama.triagewarden.organisation.CurrentMember;
import io.github.ncibioussama.triagewarden.organisation.OrganisationAccessFilter;
import io.github.ncibioussama.triagewarden.organisation.PlatformAdmin;
import io.github.ncibioussama.triagewarden.organisation.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The security rules of the control plane.
 *
 * - Every /api address needs a logged-in user. Without one it answers 401,
 * never a redirect: the console decides what to show.
 * - Most /api addresses also need a role in the user's current organisation
 * (see the rules below and organisation.Role). Without it: 403 with a code.
 * - Login is the OpenID Connect "authorization code" flow with PKCE against
 * Keycloak. The tokens stay in the server session.
 * - The browser gets a session cookie (HttpOnly, SameSite=Lax) and a CSRF
 * token in a readable cookie, which the console sends back in a header for
 * every change. A page on another site cannot read it.
 * - Sign-out is a POST with the CSRF header; the answer gives the Keycloak
 * address that ends the Keycloak session too.
 * - /internal is for the agent runtime and the scan worker only: nginx does
 * not forward it, and each address checks its own token there.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(AuthProperties.class)
class SecurityConfig {

	static final String REGISTRATION = "keycloak";

	private static final Set<String> LANGUAGES = Set.of("en", "fr");

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, ClientRegistrationRepository registrations,
			OrganisationAccessFilter organisationAccess, AuditTrail auditTrail) throws Exception {
		var api = PathPatternRequestMatcher.withDefaults().matcher("/api/**");
		var internal = PathPatternRequestMatcher.withDefaults().matcher("/internal/**");
		var logoutSuccess = new OidcClientInitiatedLogoutSuccessHandler(registrations);
		logoutSuccess.setPostLogoutRedirectUri("{baseUrl}/");
		// The console signs out with a request of its own (it carries the CSRF
		// header), so it cannot follow a redirect: it gets the Keycloak address
		// to open instead.
		logoutSuccess.setRedirectStrategy(SecurityConfig::answerWithAddress);

		http.authorizeHttpRequests((requests) -> requests
			.requestMatchers("/actuator/health", "/actuator/health/**")
			.permitAll()
			.requestMatchers(internal)
			.permitAll()
			// Any logged-in user, even without an organisation yet.
			.requestMatchers(HttpMethod.GET, "/api/me", "/api/status", "/api/benchmark/top")
			.authenticated()
			.requestMatchers(HttpMethod.PUT, "/api/me/organisation")
			.authenticated()
			.requestMatchers(HttpMethod.POST, "/api/organisations", "/api/invitations/preview",
					"/api/invitations/accept")
			.authenticated()
			// Admins: the organisation itself, its members and invitations, the settings.
			.requestMatchers(HttpMethod.GET, "/api/organisation/members")
			.hasRole(Role.VIEWER.name())
			.requestMatchers(HttpMethod.POST, "/api/organisation/leave")
			.hasRole(Role.VIEWER.name())
			// Platform admins: organisations, usage counts, suspension. No
			// organisation role: this gives no access to any organisation's data.
			.requestMatchers("/api/platform/**")
			.hasAuthority(PlatformAdmin.AUTHORITY)
			// Admins and owners: the token usage of the month.
			.requestMatchers(HttpMethod.GET, "/api/usage")
			.hasRole(Role.ADMIN.name())
			// Owners: the audit trail.
			.requestMatchers(HttpMethod.GET, "/api/organisation/audit")
			.hasRole(Role.OWNER.name())
			// Renaming or deleting a project (which deletes its reports).
			.requestMatchers(HttpMethod.PUT, "/api/projects/*")
			.hasRole(Role.ADMIN.name())
			.requestMatchers(HttpMethod.DELETE, "/api/projects/*")
			.hasRole(Role.ADMIN.name())
			.requestMatchers("/api/organisation", "/api/organisation/**", "/api/settings/**")
			.hasRole(Role.ADMIN.name())
			// Admins: connect and disconnect a Git host (roadmap B4).
			.requestMatchers("/api/git/github/**", "/api/git/gitlab")
			.hasRole(Role.ADMIN.name())
			.requestMatchers(HttpMethod.DELETE, "/api/git/connections/*")
			.hasRole(Role.ADMIN.name())
			// Reviewers: import and delete reports, run triage, scan a repository.
			.requestMatchers(HttpMethod.POST, "/api/scans", "/api/scans/code", "/api/scans/git", "/api/scans/*/cancel",
					"/api/findings/*/triage", "/api/findings/*/review", "/api/projects", "/api/scans/*/triage-all",
					"/api/scans/*/triage-all/stop")
			.hasRole(Role.REVIEWER.name())
			.requestMatchers(HttpMethod.DELETE, "/api/scans/*")
			.hasRole(Role.REVIEWER.name())
			// Viewers: read everything else of the organisation.
			.requestMatchers(HttpMethod.GET, "/api/**")
			.hasRole(Role.VIEWER.name())
			// Any other API address or method is refused until a rule allows it.
			.requestMatchers(api)
			.denyAll()
			.anyRequest()
			.authenticated())
			.addFilterBefore(organisationAccess, AuthorizationFilter.class)
			.oauth2Login((login) -> login
				.authorizationEndpoint((endpoint) -> endpoint.authorizationRequestResolver(resolver(registrations)))
				.userInfoEndpoint((userInfo) -> userInfo.userAuthoritiesMapper(SecurityConfig::platformAdminFromToken))
				.successHandler(auditTrail.afterLogin()))
			.logout((logout) -> logout.addLogoutHandler(auditTrail.onLogout()).logoutSuccessHandler(logoutSuccess))
			.csrf((csrf) -> csrf.spa().ignoringRequestMatchers(internal))
			.exceptionHandling((errors) -> errors
				.defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), api)
				.defaultAccessDeniedHandlerFor(SecurityConfig::refuseWithCode, api));
		return http.build();
	}

	/**
	 * A platform admin is a Keycloak realm role ("platform-admin"), put into
	 * the ID token by a mapper as the claim "roles". Read once at login: a
	 * role removed in Keycloak counts from the next login.
	 */
	private static Collection<? extends GrantedAuthority> platformAdminFromToken(
			Collection<? extends GrantedAuthority> authorities) {
		List<GrantedAuthority> mapped = new ArrayList<>(authorities);
		for (GrantedAuthority authority : authorities) {
			if (authority instanceof OidcUserAuthority oidc) {
				Object roles = oidc.getIdToken().getClaims().get("roles");
				if (roles instanceof Collection<?> list && list.contains(PlatformAdmin.KEYCLOAK_ROLE)) {
					mapped.add(new SimpleGrantedAuthority(PlatformAdmin.AUTHORITY));
				}
			}
		}
		return mapped;
	}

	/**
	 * Owner > admin > reviewer > viewer: a rule that asks for "viewer" lets
	 * every role in, a rule that asks for "admin" lets owners and admins in.
	 */
	@Bean
	static RoleHierarchy roleHierarchy() {
		return RoleHierarchyImpl.withDefaultRolePrefix()
			.role(Role.OWNER.name())
			.implies(Role.ADMIN.name())
			.role(Role.ADMIN.name())
			.implies(Role.REVIEWER.name())
			.role(Role.REVIEWER.name())
			.implies(Role.VIEWER.name())
			.build();
	}

	/**
	 * A 403 with a code the console understands: "csrf" (the token is missing
	 * or wrong), "no_organisation" (the user has none yet) or "forbidden" (the
	 * role is not enough).
	 */
	private static void refuseWithCode(HttpServletRequest request, HttpServletResponse response,
			AccessDeniedException denied) throws IOException {
		String code;
		if (denied instanceof CsrfException) {
			code = "csrf";
		}
		else if (request.getAttribute(OrganisationAccessFilter.SUSPENDED) != null) {
			code = "organisation_suspended";
		}
		else if (request.getAttribute(CurrentMember.ATTRIBUTE) == null) {
			code = "no_organisation";
		}
		else {
			code = "forbidden";
		}
		response.setStatus(HttpServletResponse.SC_FORBIDDEN);
		response.setContentType("application/json");
		response.getWriter().write("{\"code\":\"" + code + "\"}");
	}

	/** {"redirectUrl": "..."} instead of a 302. */
	private static void answerWithAddress(HttpServletRequest request, HttpServletResponse response, String url)
			throws IOException {
		response.setStatus(HttpServletResponse.SC_OK);
		response.setContentType("application/json");
		response.setCharacterEncoding("UTF-8");
		String escaped = url.replace("\\", "\\\\").replace("\"", "\\\"");
		response.getWriter().write("{\"redirectUrl\":\"" + escaped + "\"}");
	}

	@Bean
	ClientRegistrationRepository clientRegistrations(AuthProperties auth) {
		String browser = auth.issuer() + "/protocol/openid-connect";
		String inside = auth.internalUrl() + "/protocol/openid-connect";
		Map<String, Object> metadata = new LinkedHashMap<>();
		// Checked against the "iss" of every ID token.
		metadata.put("issuer", auth.issuer());
		// Used by the logout handler to end the Keycloak session too.
		metadata.put("end_session_endpoint", browser + "/logout");
		ClientRegistration keycloak = ClientRegistration.withRegistrationId(REGISTRATION)
			.clientId(auth.clientId())
			.clientSecret(auth.clientSecret())
			.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
			.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
			.redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
			.scope("openid", "profile", "email")
			// The browser goes to Keycloak through the public address...
			.authorizationUri(browser + "/auth")
			// ...and the control plane talks to it inside the stack.
			.tokenUri(inside + "/token")
			.jwkSetUri(inside + "/certs")
			.userInfoUri(inside + "/userinfo")
			.userNameAttributeName("preferred_username")
			.issuerUri(auth.issuer())
			.providerConfigurationMetadata(metadata)
			.build();
		return new InMemoryClientRegistrationRepository(keycloak);
	}

	/**
	 * PKCE on every login, and two options from the console: "?signup" opens
	 * the Keycloak sign-up page instead of the login page, and "?lang=fr"
	 * shows it in French.
	 */
	private static OAuth2AuthorizationRequestResolver resolver(ClientRegistrationRepository registrations) {
		var standard = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
		standard.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
		return new OAuth2AuthorizationRequestResolver() {

			@Override
			public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
				return withOptions(standard.resolve(request), request);
			}

			@Override
			public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String registrationId) {
				return withOptions(standard.resolve(request, registrationId), request);
			}
		};
	}

	private static OAuth2AuthorizationRequest withOptions(OAuth2AuthorizationRequest original,
			HttpServletRequest request) {
		if (original == null) {
			return null;
		}
		Map<String, Object> extra = new LinkedHashMap<>(original.getAdditionalParameters());
		if (request.getParameter("signup") != null) {
			extra.put("prompt", "create");
		}
		String lang = request.getParameter("lang");
		// Only known values go into the address of the login server.
		if (lang != null && LANGUAGES.contains(lang)) {
			extra.put("ui_locales", lang);
		}
		return OAuth2AuthorizationRequest.from(original).additionalParameters(extra).build();
	}
}
