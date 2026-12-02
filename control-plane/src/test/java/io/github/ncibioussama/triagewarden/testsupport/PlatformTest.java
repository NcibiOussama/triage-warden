package io.github.ncibioussama.triagewarden.testsupport;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;

/**
 * Starts the whole application on a random port, with the real PostgreSQL
 * and the real Keycloak of {@link TestInfra}. Tests call it over HTTP, logged
 * in through Keycloak with {@link TestSession}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestInfraConfig.class)
public @interface PlatformTest {
}
