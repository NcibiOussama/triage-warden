package io.github.ncibioussama.triagewarden.organisation;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;

/**
 * Organisations, roles and invitations, through real HTTP calls with real
 * Keycloak logins. Each test makes its own users and organisation, so the
 * tests do not depend on each other.
 */
@PlatformTest
class OrganisationApiTests {

	private static final String PASSWORD = "test-only-password-2"; // gitleaks:allow

	private static final Pattern ID = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"");

	private static final Pattern TOKEN = Pattern.compile("\"token\":\"([A-Za-z0-9_-]+)\"");

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	// ----- helpers

	/** A new Keycloak user, logged in, without an organisation. */
	private TestSession newUser(String name) {
		String email = name + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
		TestInfra.createUser(email, PASSWORD);
		return TestSession.login(port, email, PASSWORD);
	}

	/** A new user who owns a new organisation. */
	private TestSession newOwner() {
		TestSession owner = newUser("owner");
		owner.ensureOrganisation("Acme");
		return owner;
	}

	/** A new user who joined the owner's organisation with this role. */
	private TestSession member(TestSession owner, Role role) {
		TestSession user = newUser(role.name().toLowerCase());
		String token = token(invite(owner, user.email(), role));
		assertThat(post(user, "/api/invitations/accept", "{\"token\":\"" + token + "\"}").statusCode()).isEqualTo(200);
		return user;
	}

	private HttpResponse<String> invite(TestSession by, String email, Role role) {
		return post(by, "/api/organisation/invitations",
				"{\"email\":\"" + email + "\",\"role\":\"" + role + "\"}");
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

	private static HttpResponse<String> delete(TestSession session, String path) {
		return session.send(session.request(path).DELETE());
	}

	private static String token(HttpResponse<String> response) {
		Matcher matcher = TOKEN.matcher(response.body());
		assertThat(matcher.find()).as("a token in %s", response.body()).isTrue();
		return matcher.group(1);
	}

	private static String memberId(TestSession viewer, String email) {
		String members = get(viewer, "/api/organisation/members").body();
		int at = members.indexOf("\"email\":\"" + email + "\"");
		assertThat(at).as("%s in %s", email, members).isPositive();
		String before = members.substring(0, at);
		Matcher matcher = ID.matcher(before.substring(before.lastIndexOf('{')));
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	// ----- a new user

	@Test
	void aNewUserHasNoOrganisationAndCanOnlyCreateOne() {
		TestSession user = newUser("new");

		assertThat(get(user, "/api/me").body()).contains("\"organisation\":null", "\"organisations\":[]");
		HttpResponse<String> scans = get(user, "/api/scans");
		assertThat(scans.statusCode()).isEqualTo(403);
		assertThat(scans.body()).contains("\"code\":\"no_organisation\"");

		HttpResponse<String> created = post(user, "/api/organisations", "{\"name\":\"  Acme Security  \"}");

		assertThat(created.statusCode()).isEqualTo(201);
		assertThat(created.body()).contains("\"name\":\"Acme Security\"", "\"role\":\"OWNER\"");
		assertThat(get(user, "/api/me").body()).contains("\"organisation\":{", "\"name\":\"Acme Security\"");
		assertThat(get(user, "/api/scans").statusCode()).isEqualTo(200);
	}

	@Test
	void refusesAnEmptyOrTooLongName() {
		TestSession user = newUser("names");

		assertThat(post(user, "/api/organisations", "{\"name\":\"   \"}").body()).contains("name_required");
		assertThat(post(user, "/api/organisations", "{\"name\":\"" + "x".repeat(81) + "\"}").body())
			.contains("name_invalid");
	}

	// ----- roles

	@Test
	void aViewerReadsButChangesNothing() {
		TestSession owner = newOwner();
		TestSession viewer = member(owner, Role.VIEWER);

		assertThat(get(viewer, "/api/scans").statusCode()).isEqualTo(200);
		assertThat(get(viewer, "/api/organisation/members").statusCode()).isEqualTo(200);

		HttpResponse<String> upload = post(viewer, "/api/scans", "{}");
		assertThat(upload.statusCode()).isEqualTo(403);
		assertThat(upload.body()).contains("\"code\":\"forbidden\"");
		assertThat(delete(viewer, "/api/scans/" + UUID.randomUUID()).statusCode()).isEqualTo(403);
		assertThat(post(viewer, "/api/findings/" + UUID.randomUUID() + "/triage", "{}").statusCode()).isEqualTo(403);
		assertThat(get(viewer, "/api/settings/llm-providers").statusCode()).isEqualTo(403);
		assertThat(invite(viewer, "someone@example.test", Role.VIEWER).statusCode()).isEqualTo(403);
	}

	@Test
	void aReviewerWorksOnReportsButNotOnSettingsOrMembers() {
		TestSession owner = newOwner();
		TestSession reviewer = member(owner, Role.REVIEWER);

		// Past the role check: the request itself is then refused for its content.
		assertThat(delete(reviewer, "/api/scans/" + UUID.randomUUID()).statusCode()).isEqualTo(404);
		assertThat(get(reviewer, "/api/settings/llm-providers").statusCode()).isEqualTo(403);
		assertThat(invite(reviewer, "someone@example.test", Role.VIEWER).statusCode()).isEqualTo(403);
	}

	@Test
	void anAdminManagesSettingsAndMembersButNotOwners() {
		TestSession owner = newOwner();
		TestSession admin = member(owner, Role.ADMIN);

		assertThat(get(admin, "/api/settings/llm-providers").statusCode()).isEqualTo(200);
		assertThat(invite(admin, "reviewer@example.test", Role.REVIEWER).statusCode()).isEqualTo(201);

		HttpResponse<String> ownerInvite = invite(admin, "boss@example.test", Role.OWNER);
		assertThat(ownerInvite.statusCode()).isEqualTo(403);
		assertThat(ownerInvite.body()).contains("owner_only");
		String ownerId = memberId(admin, owner.email());
		assertThat(delete(admin, "/api/organisation/members/" + ownerId).body()).contains("owner_only");
		assertThat(put(admin, "/api/organisation/members/" + ownerId, "{\"role\":\"VIEWER\"}").body())
			.contains("owner_only");
	}

	@Test
	void aRoleChangeCountsFromTheNextRequest() {
		TestSession owner = newOwner();
		TestSession member = member(owner, Role.VIEWER);
		assertThat(get(member, "/api/settings/llm-providers").statusCode()).isEqualTo(403);

		HttpResponse<String> changed = put(owner, "/api/organisation/members/" + memberId(owner, member.email()),
				"{\"role\":\"ADMIN\"}");

		assertThat(changed.statusCode()).isEqualTo(200);
		assertThat(get(member, "/api/settings/llm-providers").statusCode()).isEqualTo(200);
	}

	@Test
	void aRemovedMemberLosesAccessAtOnce() {
		TestSession owner = newOwner();
		TestSession member = member(owner, Role.REVIEWER);

		assertThat(delete(owner, "/api/organisation/members/" + memberId(owner, member.email())).statusCode())
			.isEqualTo(204);

		assertThat(get(member, "/api/scans").body()).contains("no_organisation");
	}

	@Test
	void anOrganisationAlwaysKeepsAnOwner() {
		TestSession owner = newOwner();

		HttpResponse<String> leave = post(owner, "/api/organisation/leave", "");
		HttpResponse<String> ownRole = put(owner, "/api/organisation/members/" + memberId(owner, owner.email()),
				"{\"role\":\"VIEWER\"}");

		assertThat(leave.statusCode()).isEqualTo(409);
		assertThat(leave.body()).contains("last_owner");
		assertThat(ownRole.body()).contains("own_role");
	}

	@Test
	void aMemberIdFromAnotherOrganisationIsNotFound() {
		TestSession ownerA = newOwner();
		TestSession ownerB = newOwner();
		String idInB = memberId(ownerB, ownerB.email());

		HttpResponse<String> response = delete(ownerA, "/api/organisation/members/" + idInB);

		assertThat(response.statusCode()).isEqualTo(404);
		assertThat(get(ownerB, "/api/organisation/members").body()).contains(ownerB.email());
	}

	// ----- invitations

	@Test
	void anInvitationWorksOnceAndOnlyForItsEmail() {
		TestSession owner = newOwner();
		TestSession invited = newUser("invited");
		TestSession stranger = newUser("stranger");
		String token = token(invite(owner, invited.email(), Role.REVIEWER));
		String body = "{\"token\":\"" + token + "\"}";

		assertThat(post(stranger, "/api/invitations/preview", body).body()).contains("\"organisationName\":\"Acme\"",
				"\"role\":\"REVIEWER\"");
		HttpResponse<String> wrongPerson = post(stranger, "/api/invitations/accept", body);
		assertThat(wrongPerson.statusCode()).isEqualTo(403);
		assertThat(wrongPerson.body()).contains("invitation_other_email");

		assertThat(post(invited, "/api/invitations/accept", body).statusCode()).isEqualTo(200);
		assertThat(get(invited, "/api/me").body()).contains("\"name\":\"Acme\"", "\"role\":\"REVIEWER\"");

		HttpResponse<String> again = post(invited, "/api/invitations/accept", body);
		assertThat(again.statusCode()).isEqualTo(404);
		assertThat(again.body()).contains("invitation_invalid");
	}

	@Test
	void keepsOnlyTheHashOfTheInvitationSecret() {
		TestSession owner = newOwner();
		String token = token(invite(owner, "hash@example.test", Role.VIEWER));

		Integer clear = jdbc.queryForObject("select count(*) from invitation where token_hash = ?", Integer.class,
				token);
		Integer hashed = jdbc.queryForObject("select count(*) from invitation where token_hash = ?", Integer.class,
				OrganisationService.hash(token));

		assertThat(clear).isZero();
		assertThat(hashed).isOne();
		assertThat(get(owner, "/api/organisation/invitations").body()).contains("hash@example.test")
			.doesNotContain(token);
	}

	@Test
	void anExpiredOrRevokedInvitationIsRefused() {
		TestSession owner = newOwner();
		TestSession late = newUser("late");
		TestSession revoked = newUser("revoked");
		String lateToken = token(invite(owner, late.email(), Role.VIEWER));
		HttpResponse<String> second = invite(owner, revoked.email(), Role.VIEWER);
		String revokedToken = token(second);
		Matcher id = ID.matcher(second.body());
		assertThat(id.find()).isTrue();

		jdbc.update("update invitation set expires_at = now() - interval '1 minute' where token_hash = ?",
				OrganisationService.hash(lateToken));
		assertThat(delete(owner, "/api/organisation/invitations/" + id.group(1)).statusCode()).isEqualTo(204);

		assertThat(post(late, "/api/invitations/accept", "{\"token\":\"" + lateToken + "\"}").body())
			.contains("invitation_invalid");
		assertThat(post(revoked, "/api/invitations/accept", "{\"token\":\"" + revokedToken + "\"}").body())
			.contains("invitation_invalid");
	}

	@Test
	void refusesToInviteSomeoneWhoIsAlreadyAMember() {
		TestSession owner = newOwner();
		TestSession member = member(owner, Role.VIEWER);

		HttpResponse<String> again = invite(owner, member.email().toUpperCase(), Role.ADMIN);

		assertThat(again.statusCode()).isEqualTo(409);
		assertThat(again.body()).contains("already_member");
		assertThat(invite(owner, "not-an-email", Role.VIEWER).body()).contains("email_invalid");
	}

	// ----- several organisations

	@Test
	void aUserInTwoOrganisationsChoosesWhichOneToWorkIn() {
		TestSession ownerA = newOwner();
		TestSession ownerB = newOwner();
		TestSession both = member(ownerA, Role.VIEWER);
		String token = token(invite(ownerB, both.email(), Role.ADMIN));
		post(both, "/api/invitations/accept", "{\"token\":\"" + token + "\"}");
		// Accepting an invitation opens that organisation.
		assertThat(get(both, "/api/settings/llm-providers").statusCode()).isEqualTo(200);

		String me = get(both, "/api/me").body();
		Matcher ids = ID.matcher(me.substring(me.indexOf("\"organisations\"")));
		assertThat(ids.find()).isTrue();
		String first = ids.group(1);
		HttpResponse<String> chosen = put(both, "/api/me/organisation", "{\"organisationId\":\"" + first + "\"}");

		assertThat(chosen.statusCode()).isEqualTo(204);
		assertThat(get(both, "/api/settings/llm-providers").statusCode()).isEqualTo(403);
		assertThat(put(both, "/api/me/organisation", "{\"organisationId\":\"" + UUID.randomUUID() + "\"}").body())
			.contains("not_member");
	}
}
