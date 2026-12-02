package io.github.ncibioussama.triagewarden.identity;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the login server is.
 *
 * @param issuer the address of the realm as the browser sees it, for example
 * http://localhost:4200/auth/realms/triage-warden. Tokens name it as their
 * issuer.
 * @param internalUrl the same realm as the control plane reaches it inside
 * the stack, for example http://keycloak:8080/auth/realms/triage-warden.
 */
@ConfigurationProperties("triagewarden.auth")
record AuthProperties(String issuer, String internalUrl, String clientId, String clientSecret) {

	AuthProperties {
		require(issuer, "triagewarden.auth.issuer");
		require(internalUrl, "triagewarden.auth.internal-url");
		require(clientId, "triagewarden.auth.client-id");
		// The message names the setting, never its value.
		require(clientSecret, "triagewarden.auth.client-secret (TRIAGEWARDEN_OIDC_CLIENT_SECRET)");
		issuer = trim(issuer);
		internalUrl = trim(internalUrl);
	}

	private static void require(String value, String name) {
		if (value == null || value.isBlank()) {
			throw new IllegalStateException(name + " must be set");
		}
	}

	private static String trim(String url) {
		return url.replaceAll("/+$", "");
	}
}
