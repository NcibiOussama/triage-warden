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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;

import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/** Reviewers confirm or correct verdicts; each organisation sees the accuracy of each model. */
@PlatformTest
class ReviewApiTests {

	private static final String PASSWORD = "test-only-password-7"; // gitleaks:allow

	private static final Pattern ID = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"");

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	/** An owner with one report; returns the id of its first finding, with a verdict of the model. */
	private record Setup(TestSession owner, String scanId, String findingId) {
	}

	private Setup reportWithVerdict(String verdict, String model) throws IOException {
		TestSession owner = owner();
		String scan = id(Uploads.upload(owner, "r.sarif", sample(), null).body());
		String finding = id(get(owner, "/api/scans/" + scan + "/findings").body());
		giveVerdict(owner, scan, finding, verdict, model, Instant.now());
		return new Setup(owner, scan, finding);
	}

	/** A verdict as the triage writes it, without calling a model. */
	private void giveVerdict(TestSession owner, String scan, String finding, String verdict, String model, Instant at) {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(owner.organisationId())) {
			jdbc.update("delete from triage_result where finding_id = ?::uuid", finding);
			jdbc.update("""
					insert into triage_result (finding_id, scan_id, verdict, confidence, reason, provider_name, model,
					                           created_at, context_kind, context_lines)
					values (?::uuid, ?::uuid, ?, 80, 'reason', 'Provider', ?, ?, 'method', 10)""",
					finding, scan, verdict, model, Timestamp.from(at.truncatedTo(ChronoUnit.MICROS)));
		}
	}

	@Test
	void confirmsAVerdictAndCountsItForTheModel() throws IOException {
		Setup setup = reportWithVerdict("TRUE_POSITIVE", "model-a");

		HttpResponse<String> review = review(setup.owner(), setup.findingId(), "TRUE_POSITIVE");

		assertThat(review.statusCode()).isEqualTo(200);
		assertThat(review.body()).contains("\"confirmed\":true", "\"reviewer\":\"" + setup.owner().email() + "\"");
		assertThat(get(setup.owner(), "/api/scans/" + setup.scanId() + "/triage").body())
			.contains("\"review\":{\"correctVerdict\":\"TRUE_POSITIVE\",\"confirmed\":true");
		assertThat(get(setup.owner(), "/api/reviews/accuracy").body()).contains("\"model\":\"model-a\"",
				"\"reviewed\":1", "\"confirmed\":1", "\"missedVulnerabilities\":0");
		assertThat(get(setup.owner(), "/api/organisation/audit").body()).contains("\"action\":\"verdict.reviewed\"");
	}

	@Test
	void countsAMissedRealVulnerabilityAndOnlyTheNewestReview() throws IOException {
		Setup setup = reportWithVerdict("FALSE_POSITIVE", "model-b");

		review(setup.owner(), setup.findingId(), "FALSE_POSITIVE");
		// The reviewer looks again: it is a real vulnerability that the model missed.
		review(setup.owner(), setup.findingId(), "TRUE_POSITIVE");

		assertThat(get(setup.owner(), "/api/reviews/accuracy").body()).contains("\"model\":\"model-b\"",
				"\"reviewed\":1", "\"confirmed\":0", "\"missedVulnerabilities\":1", "\"falseAlarms\":0");
	}

	@Test
	void aNewTriageNeedsANewReviewButTheHistoryStays() throws IOException {
		Setup setup = reportWithVerdict("TRUE_POSITIVE", "model-c");
		review(setup.owner(), setup.findingId(), "FALSE_POSITIVE");

		giveVerdict(setup.owner(), setup.scanId(), setup.findingId(), "FALSE_POSITIVE", "model-d",
				Instant.now().plusSeconds(5));

		assertThat(get(setup.owner(), "/api/scans/" + setup.scanId() + "/triage").body()).contains("\"review\":null");
		assertThat(get(setup.owner(), "/api/reviews/accuracy").body()).contains("\"model\":\"model-c\"",
				"\"falseAlarms\":1");
	}

	@Test
	void refusesWhatIsNotAReview() throws IOException {
		Setup setup = reportWithVerdict("NEEDS_REVIEW", "model-e");
		String withoutVerdict = id(get(setup.owner(), "/api/scans/" + setup.scanId() + "/findings?size=50").body()
			.replaceFirst("\"id\":\"" + setup.findingId() + "\"", ""));

		assertThat(review(setup.owner(), setup.findingId(), "NEEDS_REVIEW").body()).contains("correct_verdict_invalid");
		assertThat(review(setup.owner(), withoutVerdict, "TRUE_POSITIVE").body()).contains("no_verdict");
		// An undecided verdict, once decided by a person, counts as undecided for the model.
		review(setup.owner(), setup.findingId(), "TRUE_POSITIVE");
		assertThat(get(setup.owner(), "/api/reviews/accuracy").body()).contains("\"model\":\"model-e\"",
				"\"undecided\":1", "\"confirmed\":0");
	}

	@Test
	void aViewerCannotReviewAndAnotherOrganisationSeesNothing() throws IOException {
		Setup setup = reportWithVerdict("TRUE_POSITIVE", "model-f");
		review(setup.owner(), setup.findingId(), "TRUE_POSITIVE");
		String viewerEmail = email("viewer");
		TestInfra.createUser(viewerEmail, PASSWORD);
		TestSession viewer = TestSession.login(port, viewerEmail, PASSWORD);
		String token = token(post(setup.owner(), "/api/organisation/invitations",
				"{\"email\":\"" + viewerEmail + "\",\"role\":\"VIEWER\"}").body());
		post(viewer, "/api/invitations/accept", "{\"token\":\"" + token + "\"}");
		TestSession other = owner();

		assertThat(review(viewer, setup.findingId(), "FALSE_POSITIVE").statusCode()).isEqualTo(403);
		assertThat(get(viewer, "/api/reviews/accuracy").body()).contains("model-f");
		assertThat(get(other, "/api/reviews/accuracy").body()).isEqualTo("[]");
		assertThat(review(other, setup.findingId(), "FALSE_POSITIVE").body()).contains("no_verdict");
	}

	// ----- helpers

	private TestSession owner() {
		String email = email("owner");
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("Reviewed company");
		return session;
	}

	private static String email(String name) {
		return name + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
	}

	private static HttpResponse<String> review(TestSession session, String findingId, String correct) {
		return post(session, "/api/findings/" + findingId + "/review", "{\"correctVerdict\":\"" + correct + "\"}");
	}

	private static String sample() throws IOException {
		try (InputStream in = ReviewApiTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String id(String body) {
		Matcher matcher = ID.matcher(body);
		assertThat(matcher.find()).as("an id in %s", body).isTrue();
		return matcher.group(1);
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
}
