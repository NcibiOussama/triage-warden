package io.github.ncibioussama.triagewarden.organisation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.context.ApplicationContext;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;
import io.github.ncibioussama.triagewarden.testsupport.Uploads;

/**
 * Each organisation's code and API keys are encrypted with its own key. These
 * tests look at the database as a thief with a copy of it would: as its
 * owner, without the application.
 */
@PlatformTest
class EncryptionTests {

	private static final String PASSWORD = "test-only-password-4"; // gitleaks:allow

	private static final String SOURCE = "class UserRepository { String q = \"select secret\"; }";

	private static final Pattern ID = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"");

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private OrganisationCipher cipher;

	@Autowired
	private ApplicationContext context;

	private TestSession a;

	private UUID organisationA;

	private String scanA;

	@BeforeEach
	void aCompanyWithAReportAndItsSourceCode() throws IOException {
		a = owner("a");
		organisationA = a.organisationId();
		byte[] zip = Uploads.zip(Map.of("src/main/java/com/example/UserRepository.java", SOURCE));
		scanA = id(Uploads.upload(a, "a.sarif", sample(), zip).body());
	}

	@Test
	void storesTheSourceCodeAndSnippetsOnlyEncrypted() throws SQLException {
		List<String> contents = column("select content from source_file where organisation_id = ?", organisationA);
		List<String> snippets = column("select snippet from finding where organisation_id = ? and snippet is not null",
				organisationA);

		assertThat(contents).isNotEmpty()
			.allSatisfy((value) -> assertThat(value).startsWith(OrganisationCipher.PREFIX).doesNotContain("select"));
		assertThat(snippets).isNotEmpty().allSatisfy((value) -> assertThat(value).startsWith(OrganisationCipher.PREFIX));
		// The application reads them in clear.
		assertThat(get(a, "/api/scans/" + scanA + "/findings").statusCode()).isEqualTo(200);
	}

	@Test
	void storesTheApiKeysOnlyEncryptedWithTheOrganisationKey() throws SQLException {
		post(a, "/api/settings/llm-providers", "{\"name\":\"Groq\",\"kind\":\"OPENAI_COMPATIBLE\","
				+ "\"baseUrl\":\"https://api.groq.com/openai/v1\",\"model\":\"m\",\"apiKey\":\"gsk_secret_of_a_9876\"}");

		List<String> keys = column("select api_key_ciphertext from llm_provider where organisation_id = ?",
				organisationA);

		assertThat(keys).singleElement()
			.satisfies((value) -> assertThat(value).startsWith(OrganisationCipher.PREFIX).doesNotContain("gsk_"));
	}

	@Test
	void keepsOnlyAWrappedKeyPerOrganisation() throws SQLException, IOException {
		TestSession b = owner("b");
		Uploads.upload(b, "b.sarif", sample(), null);

		List<String> wrapped = column("select wrapped_key from organisation_key where organisation_id in (?, ?)",
				organisationA, b.organisationId());

		// Two different keys, each 32 bytes wrapped with the master key (with nonce and tag: 60 bytes).
		assertThat(wrapped).hasSize(2).doesNotHaveDuplicates()
			.allSatisfy((value) -> assertThat(java.util.Base64.getDecoder().decode(value)).hasSize(60));
	}

	@Test
	void aValueCopiedToAnotherOrganisationCannotBeRead() throws SQLException, IOException {
		TestSession b = owner("b");
		String scanB = id(Uploads.upload(b, "b.sarif", sample(), null).body());
		// A thief with write access to the database copies A's encrypted snippet into B's row.
		try (Connection owner = ownerConnection(); PreparedStatement copy = owner.prepareStatement("""
				update finding set snippet = (select snippet from finding
				                              where organisation_id = ? and snippet is not null limit 1)
				where scan_id = ?""")) {
			copy.setObject(1, organisationA);
			copy.setObject(2, UUID.fromString(scanB));
			copy.executeUpdate();
		}

		HttpResponse<String> read = get(b, "/api/scans/" + scanB + "/findings");

		assertThat(read.statusCode()).isEqualTo(500);
		assertThat(read.body()).doesNotContain("select", "UserRepository");
	}

	@Test
	void deletingTheKeyOfAnOrganisationMakesItsDataUnreadable() throws SQLException {
		assertThat(get(a, "/api/scans/" + scanA + "/findings").statusCode()).isEqualTo(200);

		try (Connection owner = ownerConnection();
				PreparedStatement delete = owner.prepareStatement("delete from organisation_key where organisation_id = ?")) {
			delete.setObject(1, organisationA);
			delete.executeUpdate();
		}
		cipher.forgetKey(organisationA);

		HttpResponse<String> read = get(a, "/api/scans/" + scanA + "/findings");
		assertThat(read.statusCode()).isEqualTo(500);
		assertThat(read.body()).doesNotContain("select");
	}

	@Test
	void encryptsAtStartupWhatWasSavedInClearBefore() throws Exception {
		UUID findingId;
		try (Connection owner = ownerConnection();
				PreparedStatement clear = owner.prepareStatement(
						"update finding set snippet = 'old clear snippet' where organisation_id = ? returning id")) {
			clear.setObject(1, organisationA);
			try (ResultSet updated = clear.executeQuery()) {
				updated.next();
				findingId = updated.getObject(1, UUID.class);
			}
		}

		for (ApplicationRunner runner : context.getBeansOfType(ApplicationRunner.class).values()) {
			runner.run(new DefaultApplicationArguments());
		}

		assertThat(column("select snippet from finding where id = ?", findingId)).singleElement()
			.satisfies((value) -> assertThat(value).startsWith(OrganisationCipher.PREFIX));
		assertThat(get(a, "/api/scans/" + scanA + "/findings").body()).contains("old clear snippet");
	}

	// ----- helpers

	private TestSession owner(String name) {
		String email = name + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		TestSession session = TestSession.login(port, email, PASSWORD);
		session.ensureOrganisation("Company " + name.toUpperCase());
		return session;
	}

	/** The database owner: sees everything, like a stolen copy of the database. */
	private static Connection ownerConnection() throws SQLException {
		return DriverManager.getConnection(TestInfra.POSTGRES.getJdbcUrl(), TestInfra.POSTGRES.getUsername(),
				TestInfra.POSTGRES.getPassword());
	}

	private static List<String> column(String sql, Object... parameters) throws SQLException {
		List<String> values = new ArrayList<>();
		try (Connection owner = ownerConnection(); PreparedStatement statement = owner.prepareStatement(sql)) {
			for (int i = 0; i < parameters.length; i++) {
				statement.setObject(i + 1, parameters[i]);
			}
			try (ResultSet result = statement.executeQuery()) {
				while (result.next()) {
					values.add(result.getString(1));
				}
			}
		}
		return values;
	}

	private static String sample() throws IOException {
		try (InputStream in = EncryptionTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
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
}
