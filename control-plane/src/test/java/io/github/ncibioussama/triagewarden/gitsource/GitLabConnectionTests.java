package io.github.ncibioussama.triagewarden.gitsource;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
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
 * Roadmap B4b: an organisation connects a GitLab server with a read-only
 * access token and scans a project. GitLab is played by a local server; the
 * platform trusts its private address the way it would trust a company's
 * own GitLab (triagewarden.gitlab.allowed-private-hosts).
 */
@PlatformTest
class GitLabConnectionTests {

	private static final String PASSWORD = "test-only-password-5"; // gitleaks:allow

	private static final String WORKER_KEY = "test-scan-worker-key"; // gitleaks:allow

	/** Fake tokens, as GitLab writes them. */
	private static final String GOOD = "glpat-test-read-only-1"; // gitleaks:allow

	private static final String WRITER = "glpat-test-can-write-2"; // gitleaks:allow

	private static final String NO_SCOPE = "glpat-test-no-scope-03"; // gitleaks:allow

	private static final FakeGitLab GITLAB = new FakeGitLab();

	@DynamicPropertySource
	static void gitlab(DynamicPropertyRegistry registry) {
		registry.add("triagewarden.gitlab.allowed-private-hosts", () -> "127.0.0.1");
	}

	@AfterAll
	static void stopGitLab() {
		GITLAB.server.stop(0);
	}

	@Value("${local.server.port}")
	private int port;

	@Test
	void connectsGitLabAndScansAProjectWithoutItsTopFolder() throws Exception {
		TestSession owner = owner();

		HttpResponse<String> connected = connect(owner, GITLAB.address() + "/", GOOD);

		assertThat(connected.statusCode()).as(connected.body()).isEqualTo(201);
		assertThat(connected.body()).contains("\"provider\":\"GITLAB\"", "\"accountLogin\":\"veridocs-bot\"",
				"\"accountType\":\"Bot\"", "\"baseUrl\":\"" + GITLAB.address() + "\"",
				"\"tokenExpiresAt\":\"2027-06-30\"")
			.doesNotContain(GOOD);
		String connection = id(connected.body());
		// Stored encrypted with the organisation's key, never in clear.
		assertThat(storedToken(connection)).startsWith("twenc1:").doesNotContain(GOOD);
		assertThat(get(owner, "/api/git/connections").body()).doesNotContain(GOOD);

		assertThat(get(owner, "/api/git/repositories").body()).contains("\"provider\":\"GITLAB\"",
				"\"fullName\":\"veridocs/backend/api\"", "\"connectionId\":\"" + connection + "\"");

		HttpResponse<String> scan = scan(owner, connection, "veridocs/backend/api", "");

		assertThat(scan.statusCode()).as(scan.body()).isEqualTo(202);
		assertThat(get(owner, "/api/scans").body()).contains("\"name\":\"veridocs/backend/api@main\"",
				"\"status\":\"QUEUED\"");
		// GitLab's "project-ref-commit/" folder is dropped, so paths stay the same from scan to scan.
		// The image is left out: no scanner reads it, and it would count against the limits.
		assertThat(workerInput()).containsExactlyInAnyOrder("src/App.java", "README.md");
		String scanId = scan.body().replaceAll(".*\"id\":\"([0-9a-f-]{36})\".*", "$1");
		assertThat(get(owner, "/api/scans/" + scanId + "/activity").body()).contains("scan.skipped",
				"\"files\":1");
		assertThat(get(owner, "/api/organisation/audit").body()).contains("git.connected", "git.scan");
		assertThat(GITLAB.unexpectedAuth).isFalse();
	}

	@Test
	void refusesATokenThatCanWriteOrIsWrong() throws Exception {
		TestSession owner = owner();

		assertThat(connect(owner, GITLAB.address(), WRITER).body()).contains("token_too_powerful");
		assertThat(connect(owner, GITLAB.address(), NO_SCOPE).body()).contains("token_missing_scope");
		assertThat(connect(owner, GITLAB.address(), "glpat-made-up-token").body()).contains("token_invalid");
		// Only token characters: nothing that could break the request to GitLab.
		assertThat(connect(owner, GITLAB.address(), "glpat-x\\r\\nX-Evil: 1").body()).contains("token_invalid");
		assertThat(get(owner, "/api/git/connections").body()).contains("\"connections\":[]");
	}

	@Test
	void refusesAnAddressInsideThePlatformsNetwork() throws Exception {
		TestSession owner = owner();
		int callsBefore = GITLAB.calls.get();

		assertThat(connect(owner, "http://gitlab.example.com", GOOD).body()).contains("gitlab_address_not_https");
		// A cloud metadata service, a private network, the same in IPv6 form, a password in the address.
		assertThat(connect(owner, "https://169.254.169.254", GOOD).body()).contains("gitlab_address_private");
		assertThat(connect(owner, "https://10.0.0.5", GOOD).body()).contains("gitlab_address_private");
		assertThat(connect(owner, "https://[::ffff:10.0.0.5]", GOOD).body()).contains("gitlab_address_private");
		assertThat(connect(owner, "https://user:pass@gitlab.com", GOOD).body()).contains("gitlab_address_invalid");
		assertThat(connect(owner, "not an address", GOOD).body()).contains("gitlab_address_invalid");
		// Nothing was sent anywhere, not even to our trusted GitLab.
		assertThat(GITLAB.calls.get()).isEqualTo(callsBefore);
	}

	@Test
	void connectingAgainReplacesTheTokenAndARevokedOneIsSkipped() throws Exception {
		TestSession owner = owner();
		String first = id(connect(owner, GITLAB.address(), GOOD).body());
		String again = id(connect(owner, GITLAB.address(), GOOD).body());

		assertThat(again).isEqualTo(first);
		try {
			GITLAB.revoked = true;
			// The list still loads; the connection whose token GitLab refuses has no repositories.
			HttpResponse<String> list = get(owner, "/api/git/repositories");
			assertThat(list.statusCode()).isEqualTo(200);
			assertThat(list.body()).isEqualTo("[]");
			assertThat(scan(owner, first, "veridocs/backend/api", "").body()).contains("token_invalid");
		}
		finally {
			GITLAB.revoked = false;
		}
	}

	@Test
	void refusesWhatIsNotOneOfTheOrganisationsProjects() throws Exception {
		TestSession owner = owner();
		String connection = id(connect(owner, GITLAB.address(), GOOD).body());
		TestSession stranger = owner();

		assertThat(scan(stranger, connection, "veridocs/backend/api", "").body()).contains("connection_not_found");
		assertThat(scan(owner, connection, "veridocs/secret", "").body()).contains("repository_not_found");
		assertThat(scan(owner, connection, "veridocs/backend/api", "../../x").body()).contains("ref_invalid");
		assertThat(scan(owner, connection, "veridocs/backend/api", "missing").body()).contains("ref_not_found");
		assertThat(scan(owner, connection, "veridocs/../../x", "").body()).contains("repository_invalid");
	}

	@Test
	void onlyAnAdminConnects() throws Exception {
		TestSession owner = owner();
		String reviewerEmail = "gitlab-reviewer-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(reviewerEmail, PASSWORD);
		TestSession reviewer = TestSession.login(port, reviewerEmail, PASSWORD);
		String invitation = token(post(owner, "/api/organisation/invitations",
				"{\"email\":\"" + reviewerEmail + "\",\"role\":\"REVIEWER\"}").body());
		post(reviewer, "/api/invitations/accept", "{\"token\":\"" + invitation + "\"}");

		assertThat(connect(reviewer, GITLAB.address(), GOOD).statusCode()).isEqualTo(403);
		String connection = id(connect(owner, GITLAB.address(), GOOD).body());
		assertThat(owner.send(owner.request("/api/git/connections/" + connection).DELETE()).statusCode())
			.isEqualTo(204);
		assertThat(get(owner, "/api/git/connections").body()).contains("\"connections\":[]");
	}

	// ----- helpers

	private HttpResponse<String> connect(TestSession session, String address, String token) {
		return post(session, "/api/git/gitlab", "{\"baseUrl\":\"" + address + "\",\"token\":\"" + token + "\"}");
	}

	private HttpResponse<String> scan(TestSession session, String connection, String repository, String ref) {
		return post(session, "/api/scans/git", "{\"connectionId\":\"" + connection + "\",\"repository\":\""
				+ repository + "\",\"ref\":\"" + ref + "\"}");
	}

	/** Reads the stored token as the database holds it, past row-level security. */
	private static String storedToken(String connection) throws Exception {
		try (Connection db = DriverManager.getConnection(TestInfra.POSTGRES.getJdbcUrl(),
				TestInfra.POSTGRES.getUsername(), TestInfra.POSTGRES.getPassword());
				PreparedStatement query = db.prepareStatement(
						"select token_encrypted from git_connection where id = ?::uuid")) {
			query.setString(1, connection);
			try (ResultSet row = query.executeQuery()) {
				assertThat(row.next()).isTrue();
				return row.getString(1);
			}
		}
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
		String email = "gitlab-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("GitLab company");
		return session;
	}

	private static String id(String body) {
		Matcher id = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(body);
		assertThat(id.find()).as(body).isTrue();
		return id.group(1);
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

	/** GitLab, as far as Triage Warden uses it (API v4). */
	static final class FakeGitLab {

		final HttpServer server;

		volatile boolean revoked;

		volatile boolean unexpectedAuth;

		final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();

		FakeGitLab() {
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
			calls.incrementAndGet();
			// The raw path: "veridocs%2Fbackend%2Fapi" must stay one segment.
			String path = exchange.getRequestURI().getRawPath();
			String query = exchange.getRequestURI().getRawQuery();
			String token = exchange.getRequestHeaders().getFirst("PRIVATE-TOKEN");
			if (exchange.getRequestHeaders().getFirst("Authorization") != null) {
				unexpectedAuth = true;
			}
			if (path.equals("/api/v4/personal_access_tokens/self")) {
				if (GOOD.equals(token) && !revoked) {
					json(exchange, 200, "{\"name\":\"triage\",\"active\":true,\"revoked\":false,"
							+ "\"scopes\":[\"read_api\",\"read_repository\"],\"expires_at\":\"2027-06-30\"}");
				}
				else if (WRITER.equals(token)) {
					json(exchange, 200, "{\"active\":true,\"revoked\":false,\"scopes\":[\"api\",\"read_api\"]}");
				}
				else if (NO_SCOPE.equals(token)) {
					json(exchange, 200, "{\"active\":true,\"revoked\":false,\"scopes\":[\"read_user\"]}");
				}
				else {
					json(exchange, 401, "{\"message\":\"401 Unauthorized\"}");
				}
				return;
			}
			if (!GOOD.equals(token) || revoked) {
				json(exchange, 401, "{\"message\":\"401 Unauthorized\"}");
			}
			else if (path.equals("/api/v4/user")) {
				json(exchange, 200, "{\"username\":\"veridocs-bot\",\"bot\":true}");
			}
			else if (path.equals("/api/v4/projects") && query.contains("membership=true")) {
				json(exchange, 200, "[" + PROJECT + "]");
			}
			else if (path.equals("/api/v4/projects/veridocs%2Fbackend%2Fapi")) {
				json(exchange, 200, PROJECT);
			}
			else if (path.equals("/api/v4/projects/7/repository/archive.zip") && "sha=main".equals(query)) {
				byte[] zip = archive();
				exchange.sendResponseHeaders(200, zip.length);
				try (OutputStream out = exchange.getResponseBody()) {
					out.write(zip);
				}
			}
			else {
				json(exchange, 404, "{\"message\":\"404 Not Found\"}");
			}
		}

		private static final String PROJECT = "{\"id\":7,\"path_with_namespace\":\"veridocs/backend/api\","
				+ "\"default_branch\":\"main\",\"visibility\":\"private\"}";

		private static byte[] archive() throws IOException {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
				zip.putNextEntry(new ZipEntry("api-main-9f8e7d6c/"));
				zip.closeEntry();
				zip.putNextEntry(new ZipEntry("api-main-9f8e7d6c/src/App.java"));
				zip.write("class App {}".getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
				zip.putNextEntry(new ZipEntry("api-main-9f8e7d6c/README.md"));
				zip.write("# api".getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
				// Never read by a scanner: left out, and said in the activity log.
				zip.putNextEntry(new ZipEntry("api-main-9f8e7d6c/img/logo.png"));
				zip.write(new byte[] { (byte) 0x89, 'P', 'N', 'G' });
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
