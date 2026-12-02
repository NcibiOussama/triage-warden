package io.github.ncibioussama.triagewarden.organisation;

/**
 * The people who run the platform. Being one gives no organisation role: a
 * platform admin sees organisations and usage counts and can suspend an
 * organisation, but row-level security and the organisation keys still keep
 * every organisation's reports, code and keys out of reach.
 */
public final class PlatformAdmin {

	/** The realm role in Keycloak; scripts/make-platform-admin.sh gives it. */
	public static final String KEYCLOAK_ROLE = "platform-admin";

	/** The Spring Security authority of a platform admin. */
	public static final String AUTHORITY = "ROLE_PLATFORM_ADMIN";

	private PlatformAdmin() {
	}
}
