package io.github.ncibioussama.triagewarden.triage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntimeHealth;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/** Roadmap B6: one click triages every finding of a report that has no verdict yet. */
@PlatformTest
@TestPropertySource(properties = "triagewarden.llm.allowed-insecure-hosts=127.0.0.1")
class BatchTriageApiTests {

	private static final String PASSWORD = "test-only-password-6"; // gitleaks:allow

	private static final String KEY = "gsk_made_up_key_for_the_batch_test"; // gitleaks:allow

	private static final Pattern ID = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"");

	/** Plays the agent runtime; a closed gate holds every call, to test a running batch. */
	static class GatedAgent implements AgentRuntime {

		final AtomicInteger calls = new AtomicInteger();

		volatile CountDownLatch gate;

		volatile String failure;

		@Override
		public AgentRuntimeHealth health() {
			return new AgentRuntimeHealth(true, "test");
		}

		@Override
		public TriageAnswer triage(TriageRequest request) {
			calls.incrementAndGet();
			CountDownLatch wait = gate;
			if (wait != null) {
				try {
					wait.await(20, TimeUnit.SECONDS);
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			}
			if (failure != null) {
				throw new AgentRuntimeException(failure);
			}
			return new TriageAnswer("false_positive", 70, "The value is a constant.", "method", 12);
		}
	}

	@TestConfiguration
	static class Fakes {

		@Bean
		@Primary
		GatedAgent gatedAgent() {
			return new GatedAgent();
		}
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private GatedAgent agent;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void aCalmAgent() {
		agent.calls.set(0);
		agent.gate = null;
		agent.failure = null;
	}

	@AfterEach
	void releaseTheAgent() {
		CountDownLatch gate = agent.gate;
		if (gate != null) {
			gate.countDown();
		}
	}

	@Test
	void triagesEveryFindingWithoutAVerdictTheMostSeriousFirst() throws Exception {
		TestSession owner = ownerWithProvider();
		String scan = report(owner);
		String already = id(get(owner, "/api/scans/" + scan + "/findings").body());
		giveVerdict(owner, scan, already);

		HttpResponse<String> started = triageAll(owner, scan);

		assertThat(started.statusCode()).as(started.body()).isEqualTo(202);
		assertThat(started.body()).contains("\"status\":\"RUNNING\"", "\"total\":4",
				"\"startedBy\":\"" + owner.email() + "\"");
		String done = awaitEnd(owner, scan);
		assertThat(done).contains("\"status\":\"DONE\"", "\"done\":4", "\"failed\":0");
		assertThat(agent.calls.get()).isEqualTo(4);
		assertThat(count(get(owner, "/api/scans/" + scan + "/triage").body(), "\"findingId\"")).isEqualTo(5);
		assertThat(get(owner, "/api/scans/" + scan + "/activity").body()).contains("batch.started", "batch.done");
		assertThat(get(owner, "/api/organisation/audit").body()).contains("triage.batch_started",
				"triage.batch_done");
		// Everything has a verdict now.
		assertThat(triageAll(owner, scan).body()).contains("nothing_to_triage");
	}

	@Test
	void stopsAfterTheFindingItIsOn() throws Exception {
		TestSession owner = ownerWithProvider();
		String scan = report(owner);
		agent.gate = new CountDownLatch(1);
		triageAll(owner, scan);
		awaitFirstCall();

		HttpResponse<String> stop = post(owner, "/api/scans/" + scan + "/triage-all/stop", "{}");
		agent.gate.countDown();

		assertThat(stop.statusCode()).isEqualTo(200);
		assertThat(stop.body()).contains("\"stopRequested\":true");
		String ended = awaitEnd(owner, scan);
		assertThat(ended).contains("\"status\":\"STOPPED\"", "\"done\":1");
		assertThat(agent.calls.get()).isEqualTo(1);
		assertThat(post(owner, "/api/scans/" + scan + "/triage-all/stop", "{}").body()).contains("no_batch_running");
	}

	@Test
	void oneReportAtATimePerOrganisation() throws Exception {
		TestSession owner = ownerWithProvider();
		String first = report(owner);
		String second = report(owner);
		agent.gate = new CountDownLatch(1);
		triageAll(owner, first);

		HttpResponse<String> refused = triageAll(owner, second);

		assertThat(refused.statusCode()).isEqualTo(409);
		assertThat(refused.body()).contains("batch_running");
		post(owner, "/api/scans/" + first + "/triage-all/stop", "{}");
		agent.gate.countDown();
		awaitEnd(owner, first);
	}

	@Test
	void endsAtOnceWhenNoFindingCouldBeTriaged() throws Exception {
		TestSession owner = owner();
		String scan = report(owner);

		triageAll(owner, scan);

		assertThat(awaitEnd(owner, scan)).contains("\"status\":\"FAILED\"", "\"error\":\"no_provider\"",
				"\"done\":0");
		assertThat(get(owner, "/api/scans/" + scan + "/activity").body()).contains("batch.failed");
	}

	@Test
	void endsAfterFiveErrorsInARow() throws Exception {
		TestSession owner = ownerWithProvider();
		String scan = report(owner);
		agent.failure = "provider_error";

		triageAll(owner, scan);

		assertThat(awaitEnd(owner, scan)).contains("\"status\":\"FAILED\"", "\"error\":\"too_many_errors\"",
				"\"failed\":5");
	}

	@Test
	void anotherOrganisationCannotSeeOrStartIt() throws Exception {
		TestSession owner = ownerWithProvider();
		String scan = report(owner);
		TestSession stranger = owner();

		assertThat(triageAll(stranger, scan).statusCode()).isEqualTo(404);
		assertThat(get(stranger, "/api/scans/" + scan + "/triage-all").statusCode()).isEqualTo(204);
		assertThat(get(owner, "/api/scans/" + scan + "/triage-all").statusCode()).isEqualTo(204);
	}

	// ----- helpers

	private String awaitEnd(TestSession owner, String scan) throws InterruptedException {
		String body = "";
		for (int i = 0; i < 200; i++) {
			body = get(owner, "/api/scans/" + scan + "/triage-all").body();
			if (!body.contains("\"status\":\"RUNNING\"")) {
				return body;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("The report triage did not end: " + body);
	}

	/** Waits until the batch is on its first finding. */
	private void awaitFirstCall() throws InterruptedException {
		for (int i = 0; i < 200 && agent.calls.get() == 0; i++) {
			Thread.sleep(50);
		}
		assertThat(agent.calls.get()).isEqualTo(1);
	}

	private String report(TestSession owner) throws IOException {
		return id(Uploads.upload(owner, "r.sarif", sample(), null).body());
	}

	private void giveVerdict(TestSession owner, String scan, String finding) {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(owner.organisationId())) {
			jdbc.update("""
					insert into triage_result (finding_id, scan_id, verdict, confidence, reason, provider_name, model,
					                           created_at, context_kind, context_lines)
					values (?::uuid, ?::uuid, 'TRUE_POSITIVE', 80, 'reason', 'Provider', 'm', ?, 'method', 10)""",
					finding, scan, Timestamp.from(Instant.now().truncatedTo(ChronoUnit.MICROS)));
		}
	}

	private TestSession ownerWithProvider() {
		TestSession owner = owner();
		HttpResponse<String> provider = post(owner, "/api/settings/llm-providers",
				"{\"name\":\"Test\",\"kind\":\"OPENAI_COMPATIBLE\",\"baseUrl\":\"http://127.0.0.1:9/v1\","
						+ "\"model\":\"test-model\",\"apiKey\":\"" + KEY + "\"}");
		assertThat(provider.statusCode()).as(provider.body()).isEqualTo(201);
		return owner;
	}

	private TestSession owner() {
		String email = "batch-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("Batch company");
		return session;
	}

	private static HttpResponse<String> triageAll(TestSession session, String scan) {
		return post(session, "/api/scans/" + scan + "/triage-all", "{\"language\":\"en\"}");
	}

	private static String sample() throws IOException {
		try (InputStream in = BatchTriageApiTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static int count(String text, String part) {
		return text.split(Pattern.quote(part), -1).length - 1;
	}

	private static String id(String body) {
		Matcher matcher = ID.matcher(body);
		assertThat(matcher.find()).as("an id in %s", body).isTrue();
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
}
