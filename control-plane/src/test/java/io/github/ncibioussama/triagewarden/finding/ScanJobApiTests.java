package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/**
 * Scan workers (roadmap B2): a client sends code, a worker claims the job,
 * runs the scanners and sends the results. The test plays the worker.
 */
@PlatformTest
class ScanJobApiTests {

	private static final String PASSWORD = "test-only-password-12"; // gitleaks:allow

	private static final String WORKER_KEY = "test-scan-worker-key"; // gitleaks:allow

	private static final String BOUNDARY = "----scan-job-test";

	private static final byte[] CODE = Uploads.zip(Map.of("src/main/java/App.java", "class App {}\n"));

	private static final HttpClient HTTP = HttpClient.newHttpClient();

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private ScanJobService service;

	@Autowired
	private ScanJobRepository jobs;

	/** No test leaves a job waiting or running for the next one. */
	@AfterEach
	void endEveryJob() {
		for (ScanJob job : jobs.findAll()) {
			if (!job.getStatus().finished()) {
				job.finish(ScanJob.Status.CANCELLED, null, Instant.now());
				jobs.save(job);
			}
		}
	}

	@Test
	void aWorkerScansTheCodeAndTheFindingsLandInTheReport() throws IOException {
		TestSession owner = owner();

		HttpResponse<String> queued = scanCode(owner, CODE);
		assertThat(queued.statusCode()).isEqualTo(202);
		assertThat(queued.body()).contains("\"status\":\"QUEUED\"", "\"total\":0");
		String scan = id(queued.body());

		Matcher claim = claim(WORKER_KEY);
		String job = claim.group(1);
		String token = claim.group(2);
		assertThat(worker("GET", "/internal/scan-jobs/" + job + "/input", token, null).body())
			.isEqualTo(new String(CODE, StandardCharsets.ISO_8859_1));
		assertThat(worker("POST", "/internal/scan-jobs/" + job + "/heartbeat", token, "").body())
			.contains("\"keepGoing\":true");
		assertThat(get(owner, "/api/scans").body()).contains("\"status\":\"RUNNING\"");

		HttpResponse<String> result = worker("POST", "/internal/scan-jobs/" + job + "/result", token,
				"{\"reports\":[{\"tool\":\"opengrep\",\"sarif\":" + json(sample()) + "}]}");
		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.body()).contains("\"findings\":5");

		String list = get(owner, "/api/scans").body();
		assertThat(list).contains("\"status\":\"DONE\"", "\"total\":5");
		assertThat(get(owner, "/api/scans/" + scan + "/activity").body()).contains("scan.queued", "scan.started",
				"scan.tool", "scan.finished");
		// The code is gone with the job: the token no longer gets it.
		assertThat(worker("GET", "/internal/scan-jobs/" + job + "/input", token, null).statusCode()).isEqualTo(409);
		assertThat(get(owner, "/api/organisation/audit").body()).contains("scan.queued", "scan.finished");
	}

	@Test
	void aCancelStopsTheWorker() {
		TestSession owner = owner();
		String scan = id(scanCode(owner, CODE).body());
		Matcher claim = claim(WORKER_KEY);
		String job = claim.group(1);
		String token = claim.group(2);

		HttpResponse<String> cancelled = post(owner, "/api/scans/" + scan + "/cancel");
		assertThat(cancelled.statusCode()).isEqualTo(200);
		assertThat(cancelled.body()).contains("\"status\":\"CANCELLED\"");

		assertThat(worker("POST", "/internal/scan-jobs/" + job + "/heartbeat", token, "").body())
			.contains("\"keepGoing\":false");
		assertThat(worker("POST", "/internal/scan-jobs/" + job + "/result", token,
				"{\"reports\":[]}").statusCode()).isEqualTo(409);
		assertThat(post(owner, "/api/scans/" + scan + "/cancel").statusCode()).isEqualTo(409);
	}

	@Test
	void aSilentWorkerOrAScanThatRunsTooLongIsEnded() {
		TestSession owner = owner();
		String lost = id(scanCode(owner, CODE).body());
		claim(WORKER_KEY);
		service.expire(Instant.now().plus(2, ChronoUnit.MINUTES));
		assertThat(get(owner, "/api/scans").body()).contains("\"error\":\"worker_lost\"");

		String slow = id(scanCode(owner, CODE).body());
		claim(WORKER_KEY);
		service.expire(Instant.now().plus(15, ChronoUnit.MINUTES));
		assertThat(get(owner, "/api/scans").body()).contains("\"status\":\"TIMED_OUT\"");
		assertThat(get(owner, "/api/scans/" + lost + "/activity").body()).contains("scan.failed");
		assertThat(get(owner, "/api/scans/" + slow + "/activity").body()).contains("scan.timed_out");
	}

	@Test
	void aWorkerCanReportAFailure() {
		TestSession owner = owner();
		scanCode(owner, CODE);
		Matcher claim = claim(WORKER_KEY);

		HttpResponse<String> failed = worker("POST", "/internal/scan-jobs/" + claim.group(1) + "/failed",
				claim.group(2), "{\"reason\":\"archive_invalid\"}");

		assertThat(failed.statusCode()).isEqualTo(204);
		assertThat(get(owner, "/api/scans").body()).contains("\"status\":\"FAILED\"",
				"\"error\":\"archive_invalid\"");
	}

	@Test
	void oneOrganisationRunsOneScanAtATimeAndWaitsWithFiveAtMost() {
		TestSession owner = owner();
		for (int i = 0; i < 5; i++) {
			assertThat(scanCode(owner, CODE).statusCode()).isEqualTo(202);
		}
		HttpResponse<String> sixth = scanCode(owner, CODE);
		assertThat(sixth.statusCode()).isEqualTo(429);
		assertThat(sixth.body()).contains("too_many_scans");

		claim(WORKER_KEY);
		// Four of this organisation wait, but one runs: nothing more for it now.
		assertThat(workerClaim(WORKER_KEY).statusCode()).isEqualTo(204);

		// Another organisation is not held up behind it.
		TestSession other = owner();
		scanCode(other, CODE);
		assertThat(workerClaim(WORKER_KEY).statusCode()).isEqualTo(200);
	}

	@Test
	void onlyTheWorkerAndTheJobTokenOpenTheInternalAddresses() {
		TestSession owner = owner();
		scanCode(owner, CODE);

		assertThat(workerClaim("wrong-key").statusCode()).isEqualTo(401);
		assertThat(workerClaim(null).statusCode()).isEqualTo(401);
		Matcher claim = claim(WORKER_KEY);
		assertThat(worker("GET", "/internal/scan-jobs/" + claim.group(1) + "/input", "wrong-token", null)
			.statusCode()).isEqualTo(401);
		assertThat(worker("GET", "/internal/scan-jobs/" + UUID.randomUUID() + "/input", claim.group(2), null)
			.statusCode()).isEqualTo(401);
	}

	@Test
	void anotherOrganisationNeitherSeesNorStopsAScan() {
		TestSession a = owner();
		String scan = id(scanCode(a, CODE).body());
		TestSession b = owner();

		assertThat(get(b, "/api/scans").body()).doesNotContain(scan);
		assertThat(post(b, "/api/scans/" + scan + "/cancel").statusCode()).isEqualTo(404);
	}

	@Test
	void aViewerCannotScanAndOnlyAZipIsAccepted() {
		TestSession owner = owner();
		TestSession viewer = member(owner, "VIEWER");

		assertThat(scanCode(viewer, CODE).statusCode()).isEqualTo(403);
		HttpResponse<String> notZip = scanCode(owner, "just text".getBytes(StandardCharsets.UTF_8));
		assertThat(notZip.statusCode()).isEqualTo(400);
		assertThat(notZip.body()).contains("not_a_zip");
	}

	// ----- helpers

	private HttpResponse<String> scanCode(TestSession session, byte[] zip) {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"source\"; filename=\"code.zip\"\r\n"
				+ "Content-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.writeBytes(zip);
		body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return session.send(session.request("/api/scans/code")
			.header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
			.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())));
	}

	/** Claims a job as the worker; the matcher holds its id (1) and token (2). */
	private Matcher claim(String key) {
		HttpResponse<String> answer = workerClaim(key);
		assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
		Matcher matcher = Pattern.compile("\"jobId\":\"([0-9a-f-]{36})\",\"token\":\"([A-Za-z0-9_-]+)\"")
			.matcher(answer.body());
		assertThat(matcher.find()).as(answer.body()).isTrue();
		return matcher;
	}

	private HttpResponse<String> workerClaim(String key) {
		return worker("POST", "/internal/scan-jobs/claim", key, "");
	}

	private HttpResponse<String> worker(String method, String path, String token, String json) {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		if (json == null) {
			request.method(method, HttpRequest.BodyPublishers.noBody());
		}
		else {
			request.header("Content-Type", "application/json");
			request.method(method, HttpRequest.BodyPublishers.ofString(json));
		}
		try {
			return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.ISO_8859_1));
		}
		catch (IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	private static String sample() throws IOException {
		try (InputStream in = ScanJobApiTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String json(String text) {
		return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r")
			.replace("\t", "\\t") + "\"";
	}

	private TestSession owner() {
		TestSession session = login("owner");
		session.ensureOrganisation("Scanning company");
		return session;
	}

	private TestSession member(TestSession owner, String role) {
		TestSession member = login(role.toLowerCase());
		Matcher token = Pattern.compile("\"token\":\"([A-Za-z0-9_-]+)\"").matcher(post(owner,
				"/api/organisation/invitations", "{\"email\":\"" + member.email() + "\",\"role\":\"" + role + "\"}")
			.body());
		assertThat(token.find()).isTrue();
		post(member, "/api/invitations/accept", "{\"token\":\"" + token.group(1) + "\"}");
		return member;
	}

	private TestSession login(String name) {
		String email = name + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		return TestSession.login(port, email, PASSWORD);
	}

	private static String id(String body) {
		Matcher matcher = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(body);
		assertThat(matcher.find()).as("an id in %s", body).isTrue();
		return matcher.group(1);
	}

	private static HttpResponse<String> get(TestSession session, String path) {
		return session.send(session.request(path).GET());
	}

	private static HttpResponse<String> post(TestSession session, String path) {
		return session.send(session.request(path).POST(HttpRequest.BodyPublishers.noBody()));
	}

	private static HttpResponse<String> post(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(json)));
	}
}
