package io.github.ncibioussama.triagewarden.testsupport;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * The real PostgreSQL and the real Keycloak used by every test that starts
 * the application. They start once for the whole test run, in parallel, and
 * stop when it ends.
 *
 * Keycloak gets the same realm file as the running stack, so the tests check
 * the real login configuration.
 */
public final class TestInfra {

	public static final String CLIENT_SECRET = "test-only-client-secret"; // gitleaks:allow

	/** The account that most tests log in with. */
	public static final String OWNER_EMAIL = "owner@example.test";

	public static final String OWNER_PASSWORD = "test-only-password-1"; // gitleaks:allow

	private static final String ADMIN_PASSWORD = "test-only-admin-password"; // gitleaks:allow

	private static final String REALM = "triage-warden";

	public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
			DockerImageName.parse("postgres:17-alpine"));

	public static final GenericContainer<?> KEYCLOAK = new GenericContainer<>(
			DockerImageName.parse("quay.io/keycloak/keycloak:26.8.2"))
		.withCommand("start-dev", "--import-realm")
		.withEnv("KC_HTTP_RELATIVE_PATH", "/auth")
		.withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
		.withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", ADMIN_PASSWORD)
		.withEnv("TRIAGEWARDEN_OIDC_CLIENT_SECRET", CLIENT_SECRET)
		// The application runs on a random port in tests, so any redirect is
		// accepted here. The real stack allows exactly one address.
		.withEnv("TRIAGEWARDEN_REDIRECT_URI", "*")
		.withCopyFileToContainer(MountableFile.forHostPath(realmFile()), "/opt/keycloak/data/import/realm.json")
		.withExposedPorts(8080)
		.waitingFor(Wait.forHttp("/auth/realms/" + REALM + "/.well-known/openid-configuration")
			.forPort(8080)
			.withStartupTimeout(Duration.ofMinutes(3)));

	private static final Set<String> USERS = ConcurrentHashMap.newKeySet();

	private static final HttpClient HTTP = HttpClient.newHttpClient();

	static {
		Thread postgres = Thread.ofPlatform().start(POSTGRES::start);
		KEYCLOAK.start();
		try {
			postgres.join();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			KEYCLOAK.stop();
			POSTGRES.stop();
		}));
		createUser(OWNER_EMAIL, OWNER_PASSWORD);
	}

	private TestInfra() {
	}

	/** The realm, at the same address for the tests and for the application. */
	public static String realmUrl() {
		return "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/auth/realms/" + REALM;
	}

	/** Creates a Keycloak user once; later calls with the same email do nothing. */
	public static void createUser(String email, String password) {
		if (!USERS.add(email)) {
			return;
		}
		String base = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/auth";
		String token = adminToken(base);
		String user = """
				{"username":"%s","email":"%s","firstName":"Test","lastName":"User","enabled":true,
				 "emailVerified":true,"credentials":[{"type":"password","value":"%s","temporary":false}]}"""
			.formatted(email, email, password);
		HttpResponse<String> created = send(HttpRequest.newBuilder(URI.create(base + "/admin/realms/" + REALM + "/users"))
			.header("Authorization", "Bearer " + token)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(user))
			.build());
		if (created.statusCode() != 201) {
			throw new IllegalStateException("Could not create test user: HTTP " + created.statusCode());
		}
	}

	/** Gives a realm role (such as "platform-admin") to a user made by {@link #createUser}. */
	public static void grantRealmRole(String email, String role) {
		String base = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/auth";
		String token = adminToken(base);
		String admin = base + "/admin/realms/" + REALM;
		HttpResponse<String> users = send(HttpRequest
			.newBuilder(URI.create(admin + "/users?exact=true&username=" + URLEncoder.encode(email, StandardCharsets.UTF_8)))
			.header("Authorization", "Bearer " + token)
			.build());
		var id = java.util.regex.Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(users.body());
		if (!id.find()) {
			throw new IllegalStateException("No such test user");
		}
		HttpResponse<String> roleBody = send(HttpRequest.newBuilder(URI.create(admin + "/roles/" + role))
			.header("Authorization", "Bearer " + token)
			.build());
		HttpResponse<String> granted = send(HttpRequest
			.newBuilder(URI.create(admin + "/users/" + id.group(1) + "/role-mappings/realm"))
			.header("Authorization", "Bearer " + token)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("[" + roleBody.body() + "]"))
			.build());
		if (granted.statusCode() != 204) {
			throw new IllegalStateException("Could not give the role: HTTP " + granted.statusCode());
		}
	}

	private static String adminToken(String base) {
		String form = "grant_type=password&client_id=admin-cli&username=admin&password="
				+ URLEncoder.encode(ADMIN_PASSWORD, StandardCharsets.UTF_8);
		HttpResponse<String> response = send(
				HttpRequest.newBuilder(URI.create(base + "/realms/master/protocol/openid-connect/token"))
					.header("Content-Type", "application/x-www-form-urlencoded")
					.POST(HttpRequest.BodyPublishers.ofString(form))
					.build());
		var matcher = java.util.regex.Pattern.compile("\"access_token\":\"([^\"]+)\"").matcher(response.body());
		if (!matcher.find()) {
			throw new IllegalStateException("No admin token from Keycloak: HTTP " + response.statusCode());
		}
		return matcher.group(1);
	}

	private static HttpResponse<String> send(HttpRequest request) {
		try {
			return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	/** The realm file of the repository, found from the module folder or the repository root. */
	private static Path realmFile() {
		for (Path candidate : new Path[] { Path.of("..", "keycloak", "realm", "triage-warden-realm.json"),
				Path.of("keycloak", "realm", "triage-warden-realm.json") }) {
			if (Files.isRegularFile(candidate)) {
				return candidate.toAbsolutePath();
			}
		}
		throw new IllegalStateException("keycloak/realm/triage-warden-realm.json not found");
	}
}
