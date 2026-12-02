package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;

/** Projects group the reports of one code base (roadmap B1). */
@PlatformTest
class ProjectApiTests {

	private static final String PASSWORD = "test-only-password-11"; // gitleaks:allow

	private static final String BOUNDARY = "----project-test";

	@Value("${local.server.port}")
	private int port;

	@Test
	void aFirstReportWithoutProjectGoesToADefaultProject() throws IOException {
		TestSession owner = owner();

		assertThat(upload(owner, null).statusCode()).isEqualTo(201);

		String projects = get(owner, "/api/projects").body();
		assertThat(projects).contains("\"name\":\"Default project\"", "\"reports\":1", "\"findings\":5");
	}

	@Test
	void importsIntoAChosenProjectAndListsItsReports() throws IOException {
		TestSession owner = owner();
		String payments = id(post(owner, "/api/projects", "{\"name\":\"payments-api\",\"description\":\"Java\"}").body());
		String web = id(post(owner, "/api/projects", "{\"name\":\"web\"}").body());

		HttpResponse<String> imported = upload(owner, payments);

		assertThat(imported.statusCode()).isEqualTo(201);
		assertThat(imported.body()).contains("\"projectId\":\"" + payments + "\"");
		assertThat(get(owner, "/api/scans?project=" + payments).body()).contains("semgrep.sarif");
		assertThat(get(owner, "/api/scans?project=" + web).body()).isEqualTo("[]");
		assertThat(get(owner, "/api/projects").body()).contains("\"description\":\"Java\"");
	}

	@Test
	void keepsProjectNamesUniqueAndValid() {
		TestSession owner = owner();
		post(owner, "/api/projects", "{\"name\":\"Payments\"}");

		HttpResponse<String> twice = post(owner, "/api/projects", "{\"name\":\"payments\"}");
		assertThat(twice.statusCode()).isEqualTo(409);
		assertThat(twice.body()).contains("project_name_taken");
		assertThat(post(owner, "/api/projects", "{\"name\":\"  \"}").body()).contains("project_name_required");
		assertThat(post(owner, "/api/projects", "{\"name\":\"" + "x".repeat(81) + "\"}").body())
			.contains("project_name_invalid");
	}

	@Test
	void aReviewerCreatesProjectsButOnlyAnAdminRenamesOrDeletesThem() throws IOException {
		TestSession owner = owner();
		TestSession reviewer = member(owner, "REVIEWER");

		String project = id(post(reviewer, "/api/projects", "{\"name\":\"by-reviewer\"}").body());
		assertThat(put(reviewer, "/api/projects/" + project, "{\"name\":\"renamed\"}").statusCode()).isEqualTo(403);
		assertThat(reviewer.send(reviewer.request("/api/projects/" + project).DELETE()).statusCode()).isEqualTo(403);

		assertThat(put(owner, "/api/projects/" + project, "{\"name\":\"renamed\"}").body())
			.contains("\"name\":\"renamed\"");
		upload(owner, project);
		assertThat(owner.send(owner.request("/api/projects/" + project).DELETE()).statusCode()).isEqualTo(204);
		// Its reports went with it.
		assertThat(get(owner, "/api/scans?project=" + project).body()).isEqualTo("[]");
		assertThat(get(owner, "/api/organisation/audit").body()).contains("\"action\":\"project.created\"",
				"\"action\":\"project.renamed\"", "\"action\":\"project.deleted\"");
	}

	@Test
	void anotherOrganisationNeitherSeesNorUsesAProject() throws IOException {
		TestSession a = owner();
		String project = id(post(a, "/api/projects", "{\"name\":\"secret-project\"}").body());
		TestSession b = owner();

		assertThat(get(b, "/api/projects").body()).doesNotContain("secret-project");
		HttpResponse<String> intoA = upload(b, project);
		assertThat(intoA.statusCode()).isEqualTo(404);
		assertThat(intoA.body()).contains("project_not_found");
		assertThat(put(b, "/api/projects/" + project, "{\"name\":\"stolen\"}").statusCode()).isEqualTo(404);
	}

	// ----- helpers

	private HttpResponse<String> upload(TestSession session, String project) throws IOException {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"semgrep.sarif\"\r\n"
				+ "Content-Type: application/json\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		try (InputStream in = ProjectApiTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif")) {
			body.writeBytes(in.readAllBytes());
		}
		body.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
		if (project != null) {
			body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"project\"\r\n\r\n" + project
					+ "\r\n").getBytes(StandardCharsets.UTF_8));
		}
		body.writeBytes(("--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return session.send(session.request("/api/scans")
			.header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
			.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())));
	}

	private TestSession owner() {
		TestSession session = login("owner");
		session.ensureOrganisation("Projects company");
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
