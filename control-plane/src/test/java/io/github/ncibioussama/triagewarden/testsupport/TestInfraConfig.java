package io.github.ncibioussama.triagewarden.testsupport;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Points the application at the containers of {@link TestInfra}. */
@TestConfiguration(proxyBeanMethods = false)
public class TestInfraConfig {

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgres() {
		return TestInfra.POSTGRES;
	}

	@Bean
	DynamicPropertyRegistrar loginServer() {
		return (registry) -> {
			// In tests the browser and the server reach Keycloak at the same address.
			registry.add("triagewarden.auth.issuer", TestInfra::realmUrl);
			registry.add("triagewarden.auth.internal-url", TestInfra::realmUrl);
			registry.add("triagewarden.auth.client-secret", () -> TestInfra.CLIENT_SECRET);
		};
	}
}
