package io.github.ncibioussama.triagewarden.testsupport;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * Points the application at the containers of {@link TestInfra}, as in
 * production: migrations run as the owner of the database, the application
 * runs as the limited user that row-level security applies to.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestInfraConfig {

	/** Created by the migrations (afterMigrate.sql) with this password. */
	public static final String APP_USER = "triagewarden_app";

	public static final String APP_PASSWORD = "test-only-app-password"; // gitleaks:allow

	@Bean
	DynamicPropertyRegistrar testContainers() {
		return (registry) -> {
			registry.add("spring.datasource.url", TestInfra.POSTGRES::getJdbcUrl);
			registry.add("spring.datasource.username", () -> APP_USER);
			registry.add("spring.datasource.password", () -> APP_PASSWORD);
			registry.add("spring.flyway.url", TestInfra.POSTGRES::getJdbcUrl);
			registry.add("spring.flyway.user", TestInfra.POSTGRES::getUsername);
			registry.add("spring.flyway.password", TestInfra.POSTGRES::getPassword);
			// In tests the browser and the server reach Keycloak at the same address.
			registry.add("triagewarden.auth.issuer", TestInfra::realmUrl);
			registry.add("triagewarden.auth.internal-url", TestInfra::realmUrl);
			registry.add("triagewarden.auth.client-secret", () -> TestInfra.CLIENT_SECRET);
		};
	}
}
