package io.github.ncibioussama.triagewarden.gitsource;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;

/**
 * Roadmap B4a: an organisation connects GitHub through our App and scans a
 * repository. GitHub is played by a local server that checks the App's
 * signed token the way GitHub does.
 */
@PlatformTest
class GitHubConnectionTests {

	private static final String PASSWORD = "test-only-password-4"; // gitleaks:allow

	private static final String WORKER_KEY = "test-scan-worker-key"; // gitleaks:allow

	private static final KeyPair APP_KEY = rsa();

	private static final FakeGitHub GITHUB = new FakeGitHub();

	@DynamicPropertySource
	static void github(DynamicPropertyRegistry registry) {
		registry.add("triagewarden.github.app-id", () -> "12345");
		registry.add("triagewarden.github.app-slug", () -> "triage-warden-test");
		registry.add("triagewarden.github.client-id", () -> "Iv1.test");
		registry.add("triagewarden.github.client-secret", () -> "test-client-secret"); // gitleaks:allow
		registry.add("triagewarden.github.private-key", () -> pem(APP_KEY));
		registry.add("triagewarden.github.api-url", GITHUB::address);
		registry.add("triagewarden.github.web-url", GITHUB::address);
	}

	@AfterAll
	static void stopGitHub() {
		GITHUB.server.stop(0);
	}

	@Value("${local.server.port}")
	private int port;

	@Test
	void connectsGitHubAndScansARepositoryWithoutItsCommitFolder() throws Exception {
		TestSession owner = owner();

		String connection = connect(owner, 42, "good-code");

		assertThat(get(owner, "/api/git/connections").body()).contains("\"githubEnabled\":true",
				"\"accountLogin\":\"acme\"", "\"accountType\":\"Organization\"");
		assertThat(get(owner, "/api/git/repositories").body()).contains("\"fullName\":\"acme/api\"",
				"\"defaultBranch\":\"main\"", "\"connectionId\":\"" + connection + "\"");

		HttpResponse<String> scan = post(owner, "/api/scans/git",
				"{\"connectionId\":\"" + connection + "\",\"repository\":\"acme/api\",\"ref\":\"\"}");

		assertThat(scan.statusCode()).as(scan.body()).isEqualTo(202);
		assertThat(get(owner, "/api/scans").body()).contains("\"name\":\"acme/api@main\"", "\"status\":\"QUEUED\"");
		// Every call to GitHub as the App carried a valid token signed with the App's key.
		assertThat(GITHUB.badJwt).isFalse();
		// The worker gets the code without GitHub's "owner-repo-commit/" folder.
		assertThat(workerInput()).containsExactlyInAnyOrder("src/App.java", "README.md");
		assertThat(get(owner, "/api/organisation/audit").body()).contains("git.connected", "git.scan");
	}

	@Test
	void refusesAStateThatIsWrongUsedOrSomeoneElses() throws Exception {
		TestSession owner = owner();
		TestSession other = owner();
		String state = state(owner);

		assertThat(callback(other, 42, "good-code", state)).endsWith("git=install_state_invalid");
		assertThat(callback(owner, 42, "good-code", "made-up")).endsWith("git=install_state_invalid");
		assertThat(callback(owner, 42, "good-code", state)).endsWith("git=connected");
		// Used once only.
		assertThat(callback(owner, 42, "good-code", state)).endsWith("git=install_state_invalid");
		assertThat(get(other, "/api/git/connections").body()).contains("\"connections\":[]");
	}

	@Test
	void withoutAStateBackOnlyARecentPressOfTheSameUserCounts() throws Exception {
		TestSession owner = owner();
		TestSession other = owner();

		// GitHub sends no state when it asks the user's authorization during the install.
		assertThat(callback(owner, 42, "good-code", "")).endsWith("git=install_state_invalid");
		state(owner);
		assertThat(callback(other, 42, "good-code", "")).endsWith("git=install_state_invalid");
		assertThat(callback(owner, 42, "good-code", "")).endsWith("git=connected");
		assertThat(callback(owner, 42, "good-code", "")).endsWith("git=install_state_invalid");
	}

	@Test
	void anInstallationIdAloneProvesNothing() throws Exception {
		TestSession owner = owner();

		// The user's own GitHub code does not show installation 99.
		assertThat(callback(owner, 99, "good-code", state(owner))).endsWith("git=installation_not_yours");
		assertThat(callback(owner, 42, "bad-code", state(owner))).endsWith("git=github_code_invalid");
		assertThat(get(owner, "/api/git/connections").body()).contains("\"connections\":[]");
	}

	@Test
	void refusesWhatIsNotOneOfTheOrganisationsRepositories() throws Exception {
		TestSession owner = owner();
		String connection = connect(owner, 42, "good-code");
		TestSession stranger = owner();

		assertThat(scan(stranger, connection, "acme/api", "").body()).contains("connection_not_found");
		assertThat(scan(owner, connection, "acme/secret", "").body()).contains("repository_not_found");
		assertThat(scan(owner, connection, "acme/api", "../../x").body()).contains("ref_invalid");
		assertThat(scan(owner, connection, "acme/api", "missing").body()).contains("ref_not_found");
		assertThat(scan(owner, connection, "https://evil.example/x", "").body()).contains("repository_invalid");
	}

	@Test
	void onlyAnAdminConnectsAndDisconnects() throws Exception {
		TestSession owner = owner();
		String connection = connect(owner, 42, "good-code");
		String reviewerEmail = "git-reviewer-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(reviewerEmail, PASSWORD);
		TestSession reviewer = TestSession.login(port, reviewerEmail, PASSWORD);
		String token = token(post(owner, "/api/organisation/invitations",
				"{\"email\":\"" + reviewerEmail + "\",\"role\":\"REVIEWER\"}").body());
		post(reviewer, "/api/invitations/accept", "{\"token\":\"" + token + "\"}");

		assertThat(post(reviewer, "/api/git/github/install", "{}").statusCode()).isEqualTo(403);
		assertThat(reviewer.send(reviewer.request("/api/git/connections/" + connection).DELETE()).statusCode())
			.isEqualTo(403);
		assertThat(owner.send(owner.request("/api/git/connections/" + connection).DELETE()).statusCode())
			.isEqualTo(204);
		assertThat(get(owner, "/api/git/connections").body()).contains("\"connections\":[]");
	}

	// ----- helpers

	private String connect(TestSession owner, long installation, String code) throws Exception {
		assertThat(callback(owner, installation, code, state(owner))).endsWith("git=connected");
		Matcher id = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(get(owner, "/api/git/connections").body());
		assertThat(id.find()).isTrue();
		return id.group(1);
	}

	private String state(TestSession owner) {
		HttpResponse<String> install = post(owner, "/api/git/github/install", "{}");
		assertThat(install.statusCode()).as(install.body()).isEqualTo(200);
		Matcher url = Pattern.compile("/apps/triage-warden-test/installations/new\\?state=([A-Za-z0-9_%-]+)")
			.matcher(install.body());
		assertThat(url.find()).as(install.body()).isTrue();
		return URLDecoder.decode(url.group(1), StandardCharsets.UTF_8);
	}

	/** Plays the browser coming back from GitHub; returns where it is sent next. */
	private String callback(TestSession session, long installation, String code, String state) {
		HttpResponse<String> back = session.send(session.request("/api/git/github/callback?installation_id="
				+ installation + "&setup_action=install&code=" + code + "&state=" + state).GET());
		assertThat(back.statusCode()).as(back.body()).isEqualTo(302);
		return back.headers().firstValue("Location").orElse("");
	}

	private HttpResponse<String> scan(TestSession session, String connection, String repository, String ref) {
		return post(session, "/api/scans/git", "{\"connectionId\":\"" + connection + "\",\"repository\":\""
				+ repository + "\",\"ref\":\"" + ref + "\"}");
	}

	/** Claims the queued job as the worker would, reads its zip, then ends the job. */
	private List<String> workerInput() throws Exception {
		HttpClient http = HttpClient.newHttpClient();
		HttpResponse<String> claim = http.send(HttpRequest
			.newBuilder(URI.create("http://localhost:" + port + "/internal/scan-jobs/claim"))
			.header("Authorization", "Bearer " + WORKER_KEY)
			.POST(HttpRequest.BodyPublishers.noBody())
			.build(), HttpResponse.BodyHandlers.ofString());
		Matcher job = Pattern.compile("\"jobId\":\"([0-9a-f-]{36})\",\"token\":\"([A-Za-z0-9_-]+)\"")
			.matcher(claim.body());
		assertThat(job.find()).as(claim.body()).isTrue();
		byte[] zip = http.send(HttpRequest
			.newBuilder(URI.create("http://localhost:" + port + "/internal/scan-jobs/" + job.group(1) + "/input"))
			.header("Authorization", "Bearer " + job.group(2))
			.GET()
			.build(), HttpResponse.BodyHandlers.ofByteArray()).body();
		http.send(HttpRequest
			.newBuilder(URI.create("http://localhost:" + port + "/internal/scan-jobs/" + job.group(1) + "/failed"))
			.header("Authorization", "Bearer " + job.group(2))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("{\"reason\":\"scanner_failed\"}"))
			.build(), HttpResponse.BodyHandlers.ofString());
		List<String> names = new ArrayList<>();
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
			ZipEntry entry;
			while ((entry = in.getNextEntry()) != null) {
				names.add(entry.getName());
			}
		}
		return names;
	}

	private TestSession owner() {
		String email = "git-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("Git company");
		return session;
	}

	private static String token(String body) {
		Matcher matcher = Pattern.compile("\"token\":\"([A-Za-z0-9_-]+)\"").matcher(body);
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	private static HttpResponse<String> get(TestSession session, String path) {
		return session.send(session.request(path).GET());
	}

	private static HttpResponse<String> post(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(json)));
	}

	private static KeyPair rsa() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			return generator.generateKeyPair();
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The key as PKCS#8 PEM, with "\n" written as two characters, as in an environment variable. */
	private static String pem(KeyPair key) {
		String pem = "-----BEGIN PRIVATE KEY-----\n" // gitleaks:allow (a key made in the test)
				+ Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
					.encodeToString(key.getPrivate().getEncoded())
				+ "\n-----END PRIVATE KEY-----\n";
		return pem.replace("\n", "\\n");
	}

	/** GitHub, as far as Triage Warden uses it. */
	static final class FakeGitHub {

		final HttpServer server;

		volatile boolean badJwt;

		FakeGitHub() {
			try {
				server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			}
			catch (IOException ex) {
				throw new IllegalStateException(ex);
			}
			server.createContext("/", this::handle);
			server.start();
		}

		String address() {
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}

		private void handle(HttpExchange exchange) throws IOException {
			String path = exchange.getRequestURI().getPath();
			String auth = exchange.getRequestHeaders().getFirst("Authorization");
			String method = exchange.getRequestMethod();
			if (method.equals("POST") && path.equals("/login/oauth/access_token")) {
				String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				boolean good = form.contains("code=good-code") && form.contains("client_secret=test-client-secret");
				json(exchange, 200, good ? "{\"access_token\":\"user-token\"}" : "{\"error\":\"bad_verification_code\"}");
			}
			else if (path.equals("/user/installations") && "Bearer user-token".equals(auth)) {
				json(exchange, 200, "{\"installations\":[{\"id\":42,\"account\":{\"login\":\"acme\",\"type\":\"Organization\"}}]}");
			}
			else if (method.equals("POST") && path.startsWith("/app/installations/")) {
				if (!validJwt(auth)) {
					badJwt = true;
					json(exchange, 401, "{}");
				}
				else if (path.equals("/app/installations/42/access_tokens")) {
					json(exchange, 201, "{\"token\":\"installation-token\",\"expires_at\":\""
							+ Instant.now().plusSeconds(3600) + "\"}");
				}
				else {
					json(exchange, 404, "{}");
				}
			}
			else if (!"Bearer installation-token".equals(auth) && !path.startsWith("/download/")) {
				json(exchange, 401, "{}");
			}
			else if (path.equals("/installation/repositories")) {
				json(exchange, 200, "{\"repositories\":[" + REPO + "]}");
			}
			else if (path.equals("/repos/acme/api")) {
				json(exchange, 200, REPO);
			}
			else if (path.equals("/repos/acme/api/zipball/main")) {
				exchange.getResponseHeaders().add("Location", address() + "/download/acme-api-1a2b3c4.zip");
				exchange.sendResponseHeaders(302, -1);
				exchange.close();
			}
			else if (path.equals("/download/acme-api-1a2b3c4.zip") && auth == null) {
				byte[] zip = zipball();
				exchange.sendResponseHeaders(200, zip.length);
				try (OutputStream out = exchange.getResponseBody()) {
					out.write(zip);
				}
			}
			else {
				json(exchange, 404, "{\"message\":\"Not Found\"}");
			}
		}

		private static final String REPO = "{\"full_name\":\"acme/api\",\"default_branch\":\"main\",\"private\":true}";

		/** Checks the App's token as GitHub does: RS256 with the App's public key, issuer = App id, not expired. */
		private static boolean validJwt(String auth) {
			if (auth == null || !auth.startsWith("Bearer ")) {
				return false;
			}
			String[] parts = auth.substring(7).split("\\.");
			if (parts.length != 3) {
				return false;
			}
			try {
				Signature signature = Signature.getInstance("SHA256withRSA");
				signature.initVerify(APP_KEY.getPublic());
				signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
				String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
				Matcher exp = Pattern.compile("\"exp\":(\\d+)").matcher(payload);
				return signature.verify(Base64.getUrlDecoder().decode(parts[2])) && payload.contains("\"iss\":\"12345\"")
						&& exp.find() && Long.parseLong(exp.group(1)) > Instant.now().getEpochSecond()
						&& Long.parseLong(exp.group(1)) <= Instant.now().getEpochSecond() + 600;
			}
			catch (Exception ex) {
				return false;
			}
		}

		private static byte[] zipball() throws IOException {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
				zip.putNextEntry(new ZipEntry("acme-api-1a2b3c4/"));
				zip.closeEntry();
				zip.putNextEntry(new ZipEntry("acme-api-1a2b3c4/src/App.java"));
				zip.write("class App {}".getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
				zip.putNextEntry(new ZipEntry("acme-api-1a2b3c4/README.md"));
				zip.write("# api".getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
			}
			return bytes.toByteArray();
		}

		private static void json(HttpExchange exchange, int status, String body) throws IOException {
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		}
	}
}
