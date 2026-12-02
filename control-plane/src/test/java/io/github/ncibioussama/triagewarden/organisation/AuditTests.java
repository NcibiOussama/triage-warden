package io.github.ncibioussama.triagewarden.organisation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/** The audit trail: complete, for owners only, per organisation, and append-only. */
@PlatformTest
class AuditTests {

	private static final String PASSWORD = "test-only-password-5"; // gitleaks:allow

	private static final String API_KEY = "gsk_audit_secret_4321"; // gitleaks:allow

	private static final Pattern ACTION = Pattern.compile("\"action\":\"([a-z_.]+)\"");

	private static final Pattern ID = Pattern.compile("\"id\":\"?([0-9a-f-]+)\"?");

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void recordsWhatTheTeamDoesNewestFirstWithoutSecrets() throws IOException {
		String email = newEmail("owner");
		TestSession owner = owner(email);
		post(owner, "/api/organisation/invitations", "{\"email\":\"colleague@example.test\",\"role\":\"REVIEWER\"}");
		post(owner, "/api/settings/llm-providers", "{\"name\":\"Groq\",\"kind\":\"OPENAI_COMPATIBLE\","
				+ "\"baseUrl\":\"https://api.groq.com/openai/v1\",\"model\":\"m\",\"apiKey\":\"" + API_KEY + "\"}");
		String scan = firstId(Uploads.upload(owner, "audit.sarif", sample(), null).body());
		owner.send(owner.request("/api/scans/" + scan).DELETE());
		// A second login: the first one happened before the organisation existed.
		TestSession again = TestSession.login(port, email, PASSWORD);

		HttpResponse<String> audit = get(again, "/api/organisation/audit");

		assertThat(audit.statusCode()).isEqualTo(200);
		assertThat(actions(audit.body())).containsExactly("auth.login", "scan.deleted", "scan.imported",
				"provider.created", "invitation.created", "organisation.created");
		assertThat(audit.body()).contains("\"actor\":\"" + email + "\"", "\"target\":\"audit.sarif\"",
				"\"target\":\"colleague@example.test\"", "\"address\":\"https://api.groq.com/openai/v1\"")
			.doesNotContain(API_KEY, "token");
	}

	@Test
	void recordsRoleChangesAndRemovals() {
		TestSession owner = owner(newEmail("owner"));
		String memberEmail = newEmail("member");
		TestInfra.createUser(memberEmail, PASSWORD);
		TestSession member = TestSession.login(port, memberEmail, PASSWORD);
		String token = token(post(owner, "/api/organisation/invitations",
				"{\"email\":\"" + memberEmail + "\",\"role\":\"VIEWER\"}").body());
		post(member, "/api/invitations/accept", "{\"token\":\"" + token + "\"}");
		String memberId = memberId(owner, memberEmail);
		put(owner, "/api/organisation/members/" + memberId, "{\"role\":\"ADMIN\"}");
		owner.send(owner.request("/api/organisation/members/" + memberId).DELETE());

		String audit = get(owner, "/api/organisation/audit").body();

		assertThat(actions(audit)).startsWith("member.removed", "member.role_changed", "invitation.accepted",
				"invitation.created");
		assertThat(audit).contains("\"from\":\"VIEWER\"", "\"to\":\"ADMIN\"", "\"actor\":\"" + memberEmail + "\"");
	}

	@Test
	void onlyOwnersReadTheAudit() {
		TestSession owner = owner(newEmail("owner"));
		String adminEmail = newEmail("admin");
		TestInfra.createUser(adminEmail, PASSWORD);
		TestSession admin = TestSession.login(port, adminEmail, PASSWORD);
		String token = token(post(owner, "/api/organisation/invitations",
				"{\"email\":\"" + adminEmail + "\",\"role\":\"ADMIN\"}").body());
		post(admin, "/api/invitations/accept", "{\"token\":\"" + token + "\"}");

		assertThat(get(admin, "/api/organisation/audit").statusCode()).isEqualTo(403);
		assertThat(get(owner, "/api/organisation/audit").statusCode()).isEqualTo(200);
	}

	@Test
	void eachOrganisationSeesOnlyItsOwnAudit() {
		TestSession a = owner(newEmail("a"));
		TestSession b = owner(newEmail("b"));
		post(a, "/api/organisation/invitations", "{\"email\":\"only-in-a@example.test\",\"role\":\"VIEWER\"}");

		assertThat(get(b, "/api/organisation/audit").body()).doesNotContain("only-in-a@example.test");
		assertThat(actions(get(b, "/api/organisation/audit").body())).containsExactly("organisation.created");
	}

	@Test
	void pagesBackWithBefore() {
		TestSession owner = owner(newEmail("owner"));
		for (int i = 0; i < 3; i++) {
			post(owner, "/api/organisation/invitations", "{\"email\":\"p" + i + "@example.test\",\"role\":\"VIEWER\"}");
		}
		String all = get(owner, "/api/organisation/audit").body();
		Matcher ids = Pattern.compile("\"id\":(\\d+)").matcher(all);
		assertThat(ids.find()).isTrue();
		assertThat(ids.find()).isTrue();
		String second = ids.group(1);

		String older = get(owner, "/api/organisation/audit?before=" + second).body();

		assertThat(actions(older)).containsExactly("invitation.created", "organisation.created");
	}

	@Test
	void theApplicationCannotChangeNorDeleteAnAuditLine() {
		TestSession owner = owner(newEmail("owner"));
		try (OrganisationContext.Scope scope = OrganisationContext.enter(owner.organisationId())) {
			assertThat(jdbc.queryForObject("select count(*) from audit_event", Integer.class)).isPositive();

			assertThatThrownBy(() -> jdbc.update("update audit_event set action = 'nothing'"))
				.isInstanceOf(DataAccessException.class)
				.rootCause()
				.hasMessageContaining("permission denied");
			assertThatThrownBy(() -> jdbc.update("delete from audit_event"))
				.isInstanceOf(DataAccessException.class)
				.rootCause()
				.hasMessageContaining("permission denied");
			assertThatThrownBy(() -> jdbc.execute("truncate audit_event"))
				.isInstanceOf(DataAccessException.class);
		}
	}

	@Test
	void evenTheOwnerOfTheDatabaseCannotChangeNorDeleteAnAuditLine() throws SQLException {
		owner(newEmail("owner"));
		try (Connection databaseOwner = DriverManager.getConnection(TestInfra.POSTGRES.getJdbcUrl(),
				TestInfra.POSTGRES.getUsername(), TestInfra.POSTGRES.getPassword());
				Statement statement = databaseOwner.createStatement()) {
			assertThatThrownBy(() -> statement.executeUpdate("update audit_event set action = 'nothing'"))
				.hasMessageContaining("append-only");
			assertThatThrownBy(() -> statement.executeUpdate("delete from audit_event"))
				.hasMessageContaining("append-only");
			assertThatThrownBy(() -> statement.execute("truncate audit_event")).hasMessageContaining("append-only");
		}
	}

	// ----- helpers

	private static String newEmail(String name) {
		return name + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
	}

	private TestSession owner(String email) {
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("Audited company");
		return session;
	}

	private static List<String> actions(String body) {
		List<String> actions = new ArrayList<>();
		Matcher matcher = ACTION.matcher(body);
		while (matcher.find()) {
			actions.add(matcher.group(1));
		}
		return actions;
	}

	private static String firstId(String body) {
		Matcher matcher = ID.matcher(body);
		assertThat(matcher.find()).as("an id in %s", body).isTrue();
		return matcher.group(1);
	}

	private static String token(String body) {
		Matcher matcher = Pattern.compile("\"token\":\"([A-Za-z0-9_-]+)\"").matcher(body);
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	private static String memberId(TestSession viewer, String email) {
		String members = get(viewer, "/api/organisation/members").body();
		int at = members.indexOf("\"email\":\"" + email + "\"");
		String before = members.substring(0, at);
		return firstId(before.substring(before.lastIndexOf('{')));
	}

	private static String sample() throws IOException {
		try (InputStream in = AuditTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static HttpResponse<String> get(TestSession session, String path) {
		return session.send(session.request(path).GET());
	}

	private static HttpResponse<String> post(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(json)));
	}

	private static HttpResponse<String> put(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.PUT(HttpRequest.BodyPublishers.ofString(json)));
	}
}
