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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestInfraConfig;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/**
 * Two client companies, A and B, on the same platform. B tries to read,
 * change and delete A's data, first through the API like a user, then
 * directly in the database like a bug in our code would. Every attempt must
 * fail. These tests run on every pull request.
 */
@PlatformTest
class IsolationTests {

	private static final String PASSWORD = "test-only-password-3"; // gitleaks:allow

	private static final Pattern ID = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"");

	/** Tables of the platform itself, not of a client: no organisation column. */
	private static final List<String> PLATFORM_TABLES = List.of("organisation", "membership", "invitation",
			"flyway_schema_history", "benchmark_case", "benchmark_run", "benchmark_result", "scan_job",
			"triage_batch");

	@Value("${local.server.port}")
	private int port;

	/** The application's own connection pool: the limited user, with the organisation set. */
	@Autowired
	private JdbcTemplate jdbc;

	private TestSession a;

	private TestSession b;

	private UUID organisationA;

	private UUID organisationB;

	private String scanA;

	private String findingA;

	private String providerA;

	@BeforeEach
	void twoCompaniesAndADataSetOfA() throws IOException {
		a = owner("a");
		b = owner("b");
		organisationA = a.organisationId();
		organisationB = b.organisationId();
		scanA = id(Uploads.upload(a, "a.sarif", sample(), null).body());
		findingA = id(get(a, "/api/scans/" + scanA + "/findings").body());
		providerA = id(post(a, "/api/settings/llm-providers",
				"{\"name\":\"Groq\",\"kind\":\"OPENAI_COMPATIBLE\",\"baseUrl\":\"https://api.groq.com/openai/v1\","
						+ "\"model\":\"m\",\"apiKey\":\"key-of-a-1234\"}")
			.body());
	}

	// ----- through the API, as a user of B

	@Test
	void bDoesNotSeeTheReportsOfA() {
		assertThat(get(b, "/api/scans").body()).doesNotContain(scanA).isEqualTo("[]");
		assertThat(get(b, "/api/scans/" + scanA + "/findings").statusCode()).isEqualTo(404);
		assertThat(get(b, "/api/scans/" + scanA + "/activity").body()).isEqualTo("[]");
		assertThat(get(b, "/api/scans/" + scanA + "/triage").body()).doesNotContain(findingA);
	}

	@Test
	void bCannotDeleteNorTriageTheReportsOfA() {
		assertThat(b.send(b.request("/api/scans/" + scanA).DELETE()).statusCode()).isEqualTo(404);
		assertThat(post(b, "/api/findings/" + findingA + "/triage", "{}").statusCode()).isEqualTo(404);

		assertThat(get(a, "/api/scans").body()).contains(scanA);
		assertThat(get(a, "/api/scans/" + scanA + "/findings").statusCode()).isEqualTo(200);
	}

	@Test
	void bDoesNotSeeNorChangeTheProvidersOfA() {
		String list = get(b, "/api/settings/llm-providers").body();
		assertThat(list).isEqualTo("[]");

		String change = "{\"name\":\"Mine\",\"kind\":\"OPENAI_COMPATIBLE\",\"baseUrl\":\"https://evil.example.com/v1\","
				+ "\"model\":\"m\",\"apiKey\":\"k\"}";
		assertThat(put(b, "/api/settings/llm-providers/" + providerA, change).statusCode()).isEqualTo(404);
		assertThat(post(b, "/api/settings/llm-providers/" + providerA + "/default", "").statusCode()).isEqualTo(404);
		assertThat(b.send(b.request("/api/settings/llm-providers/" + providerA).DELETE()).statusCode())
			.isEqualTo(404);

		assertThat(get(a, "/api/settings/llm-providers").body()).contains(providerA, "\"name\":\"Groq\"")
			.contains("api.groq.com");
	}

	@Test
	void eachCompanyNamesItsProvidersFreely() {
		HttpResponse<String> sameName = post(b, "/api/settings/llm-providers",
				"{\"name\":\"Groq\",\"kind\":\"OPENAI_COMPATIBLE\",\"baseUrl\":\"https://api.groq.com/openai/v1\","
						+ "\"model\":\"m\",\"apiKey\":\"key-of-b-5678\"}");

		assertThat(sameName.statusCode()).isEqualTo(201);
	}

	@Test
	void aTriageOfBNeverUsesTheProviderOfA() throws IOException {
		String scanB = id(Uploads.upload(b, "b.sarif", sample(), null).body());
		String findingB = id(get(b, "/api/scans/" + scanB + "/findings").body());

		HttpResponse<String> triage = post(b, "/api/findings/" + findingB + "/triage", "{}");

		// A has a provider; B has none, and must not borrow A's.
		assertThat(triage.body()).contains("no_provider");
	}

	// ----- in the database, as a bug in our code would try

	@Test
	void withoutAnOrganisationAQuerySeesNoRow() {
		assertThat(countAsOwner("scan")).isPositive();

		assertThat(jdbc.queryForObject("select count(*) from scan", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from llm_provider", Integer.class)).isZero();
	}

	@Test
	void asBAQueryWithoutAnyWhereStillSeesOnlyB() {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisationB)) {
			assertThat(jdbc.queryForObject("select count(*) from scan where id = ?::uuid", Integer.class, scanA))
				.isZero();
			assertThat(jdbc.queryForObject("select count(*) from finding", Integer.class)).isZero();
			assertThat(jdbc.queryForObject("select count(*) from source_file", Integer.class)).isZero();
			assertThat(jdbc.queryForObject("select count(*) from activity_event", Integer.class)).isZero();
			assertThat(jdbc.queryForObject("select count(*) from llm_provider", Integer.class)).isZero();
		}
	}

	@Test
	void asBUpdatesAndDeletesDoNotReachTheRowsOfA() {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisationB)) {
			assertThat(jdbc.update("update scan set name = 'stolen'")).isZero();
			assertThat(jdbc.update("update llm_provider set base_url = 'https://evil.example.com'")).isZero();
			assertThat(jdbc.update("delete from finding")).isZero();
			assertThat(jdbc.update("delete from scan")).isZero();
		}
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisationA)) {
			assertThat(jdbc.queryForObject("select name from scan where id = ?::uuid", String.class, scanA))
				.isEqualTo("a.sarif");
			assertThat(jdbc.queryForObject("select count(*) from finding", Integer.class)).isPositive();
		}
	}

	@Test
	void asBARowCannotBeWrittenForA() throws SQLException {
		UUID projectA;
		try (Connection owner = ownerConnection(); Statement statement = owner.createStatement();
				ResultSet result = statement.executeQuery("select project_id from scan where id = '" + scanA + "'")) {
			result.next();
			projectA = result.getObject(1, UUID.class);
		}
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisationB)) {
			assertThatThrownBy(() -> jdbc.update(
					"insert into scan (id, name, tool, imported_at, critical_count, high_count, medium_count, "
							+ "low_count, organisation_id, project_id) values (?, 'x', 't', now(), 0, 0, 0, 0, ?, ?)",
					UUID.randomUUID(), organisationA, projectA))
				.isInstanceOf(DataAccessException.class)
				.rootCause().hasMessageContaining("row-level security");
			// B's own rows, written without an organisation: PostgreSQL fills in B...
			UUID projectB = UUID.randomUUID();
			jdbc.update("insert into project (id, name, created_at) values (?, 'B project', now())", projectB);
			UUID scanB = UUID.randomUUID();
			jdbc.update("insert into scan (id, name, tool, imported_at, critical_count, high_count, medium_count, "
					+ "low_count, project_id) values (?, 'b', 't', now(), 0, 0, 0, 0, ?)", scanB, projectB);
			assertThat(jdbc.queryForObject("select organisation_id from scan where id = ?", UUID.class, scanB))
				.isEqualTo(organisationB);
			// ...and refuses to hand it over to A.
			assertThatThrownBy(() -> jdbc.update("update scan set organisation_id = ? where id = ?", organisationA,
					scanB))
				.isInstanceOf(DataAccessException.class)
				.rootCause().hasMessageContaining("row-level security");
		}
	}

	@Test
	void aRowOfBCannotPointToAReportOfA() {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisationB)) {
			assertThatThrownBy(() -> jdbc.update(
					"insert into finding (id, scan_id, rule_id, message, severity, severity_rank) "
							+ "values (?, ?::uuid, 'r', 'm', 'LOW', 3)",
					UUID.randomUUID(), scanA))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("finding_scan_same_organisation");
		}
	}

	// ----- the guards that keep it true for future tables

	@Test
	void everyTableOfClientDataHasItsOrganisationAndRowLevelSecurity() throws SQLException {
		List<String> problems = new ArrayList<>();
		try (Connection owner = ownerConnection(); Statement statement = owner.createStatement();
				ResultSet tables = statement.executeQuery("""
						select c.relname, c.relrowsecurity, c.relforcerowsecurity,
						       exists (select 1 from information_schema.columns k
						               where k.table_schema = 'public' and k.table_name = c.relname
						                 and k.column_name = 'organisation_id' and k.is_nullable = 'NO'),
						       exists (select 1 from pg_policies p
						               where p.schemaname = 'public' and p.tablename = c.relname)
						from pg_class c join pg_namespace n on n.oid = c.relnamespace
						where n.nspname = 'public' and c.relkind = 'r'
						""")) {
			while (tables.next()) {
				String table = tables.getString(1);
				if (PLATFORM_TABLES.contains(table)) {
					continue;
				}
				if (!tables.getBoolean(2) || !tables.getBoolean(3) || !tables.getBoolean(4) || !tables.getBoolean(5)) {
					problems.add(table);
				}
			}
		}
		assertThat(problems).as("tables without organisation_id, forced row-level security and a policy")
			.isEmpty();
	}

	@Test
	void theApplicationUserCannotBypassTheIsolation() {
		assertThat(jdbc.queryForObject("select current_user", String.class)).isEqualTo(TestInfraConfig.APP_USER);
		assertThat(jdbc.queryForObject(
				"select rolsuper or rolbypassrls or rolcreaterole from pg_roles where rolname = current_user",
				Boolean.class))
			.isFalse();
		assertThatThrownBy(() -> jdbc.queryForObject("select count(*) from flyway_schema_history", Integer.class))
			.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.execute("alter table scan disable row level security"))
			.isInstanceOf(DataAccessException.class);
		// With row security off, PostgreSQL refuses the query instead of skipping the rules.
		assertThatThrownBy(() -> jdbc.execute("set row_security = off; select count(*) from scan"))
			.isInstanceOf(DataAccessException.class);
		jdbc.execute("reset row_security");
	}

	// ----- helpers

	private TestSession owner(String name) {
		String email = name + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("Company " + name.toUpperCase());
		return session;
	}

	/** The database owner sees everything: used only to check that data exists. */
	private static Connection ownerConnection() throws SQLException {
		return DriverManager.getConnection(TestInfra.POSTGRES.getJdbcUrl(), TestInfra.POSTGRES.getUsername(),
				TestInfra.POSTGRES.getPassword());
	}

	private static int countAsOwner(String table) {
		try (Connection owner = ownerConnection(); Statement statement = owner.createStatement();
				ResultSet result = statement.executeQuery("select count(*) from " + table)) {
			result.next();
			return result.getInt(1);
		}
		catch (SQLException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String sample() throws IOException {
		try (InputStream in = IsolationTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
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

	private static HttpResponse<String> put(TestSession session, String path, String json) {
		return session.send(session.request(path)
			.header("Content-Type", "application/json")
			.PUT(HttpRequest.BodyPublishers.ofString(json)));
	}
}
