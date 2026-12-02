package io.github.ncibioussama.triagewarden.identity;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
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
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The security rules of the control plane.
 *
 * - Every /api address needs a logged-in user. Without one it answers 401,
 * never a redirect: the console decides what to show.
 * - Login is the OpenID Connect "authorization code" flow with PKCE against
 * Keycloak. The tokens stay in the server session.
 * - The browser gets a session cookie (HttpOnly, SameSite=Lax) and a CSRF
 * token in a readable cookie, which the console sends back in a header for
 * every change. A page on another site cannot read it.
 * - Sign-out is a POST with the CSRF header; the answer gives the Keycloak
 * address that ends the Keycloak session too.
 * - /internal is for the agent runtime only: nginx does not forward it, and
 * the LLM gateway checks its own session token there.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(AuthProperties.class)
class SecurityConfig {

	static final String REGISTRATION = "keycloak";

	private static final Set<String> LANGUAGES = Set.of("en", "fr");

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, ClientRegistrationRepository registrations)
			throws Exception {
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
			.anyRequest()
			.authenticated())
			.oauth2Login((login) -> login
				.authorizationEndpoint((endpoint) -> endpoint.authorizationRequestResolver(resolver(registrations)))
				.defaultSuccessUrl("/", true))
			.logout((logout) -> logout.logoutSuccessHandler(logoutSuccess))
			.csrf((csrf) -> csrf.spa().ignoringRequestMatchers(internal))
			.exceptionHandling((errors) -> errors
				.defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), api));
		return http.build();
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
