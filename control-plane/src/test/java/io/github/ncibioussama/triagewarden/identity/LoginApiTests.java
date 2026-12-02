package io.github.ncibioussama.triagewarden.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestInfra;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;

/** The login rules, checked with a real Keycloak and real HTTP requests. */
@PlatformTest
class LoginApiTests {

	private static final String PROVIDER = """
			{"name":"Groq","kind":"OPENAI_COMPATIBLE","baseUrl":"https://api.groq.com/openai/v1","model":"m"}""";

	@Value("${local.server.port}")
	private int port;

	private TestSession anonymous() {
		return TestSession.anonymous(port);
	}

	@Test
	void answers401WithoutARedirectWhenNobodyIsLoggedIn() {
		for (String path : new String[] { "/api/status", "/api/me", "/api/scans", "/api/settings/llm-providers" }) {
			HttpResponse<String> response = anonymous().send(anonymous().request(path).GET());

			assertThat(response.statusCode()).as(path).isEqualTo(401);
			assertThat(response.headers().firstValue("Location")).as(path).isEmpty();
		}
	}

	@Test
	void startsTheLoginWithPkceAtTheBrowserAddressOfKeycloak() {
		TestSession browser = anonymous();

		String location = browser.send(browser.request("/oauth2/authorization/keycloak").GET())
			.headers()
			.firstValue("Location")
			.orElseThrow();

		assertThat(location).startsWith(TestInfra.realmUrl() + "/protocol/openid-connect/auth?")
			.contains("code_challenge_method=S256", "code_challenge=", "client_id=triage-warden-console",
					"scope=openid%20profile%20email")
			.doesNotContain("prompt=", "ui_locales=");
	}

	@Test
	void opensTheSignUpPageInTheChosenLanguage() {
		TestSession browser = anonymous();

		String signUp = browser.send(browser.request("/oauth2/authorization/keycloak?signup&lang=fr").GET())
			.headers()
			.firstValue("Location")
			.orElseThrow();
		String unknownLanguage = browser.send(browser.request("/oauth2/authorization/keycloak?lang=xx").GET())
			.headers()
			.firstValue("Location")
			.orElseThrow();

		assertThat(signUp).contains("prompt=create", "ui_locales=fr");
		assertThat(unknownLanguage).doesNotContain("ui_locales");
	}

	@Test
	void logsInThroughKeycloakAndKnowsWhoIsThere() {
		TestSession owner = TestSession.login(port, TestInfra.OWNER_EMAIL, TestInfra.OWNER_PASSWORD);

		HttpResponse<String> me = owner.send(owner.request("/api/me").GET());

		assertThat(me.statusCode()).isEqualTo(200);
		assertThat(me.body()).contains("\"email\":\"" + TestInfra.OWNER_EMAIL + "\"", "\"name\":\"Test User\"");
		// No token ever reaches the browser.
		assertThat(me.body()).doesNotContain("token", "eyJ");
	}

	@Test
	void givesASessionCookieThatScriptsCannotReadAndACsrfCookieTheyCan() {
		TestSession owner = TestSession.login(port, TestInfra.OWNER_EMAIL, TestInfra.OWNER_PASSWORD);

		assertThat(owner.cookie("tw_session")).isNotBlank();
		assertThat(owner.cookie("XSRF-TOKEN")).isNotBlank();
		HttpResponse<String> response = owner.send(owner.request("/api/me").GET());
		assertThat(response.statusCode()).isEqualTo(200);
		// The flags of the session cookie are set when it is created: check them on a fresh login.
		TestSession fresh = anonymous();
		String setCookie = String.join("\n", fresh.send(fresh.request("/oauth2/authorization/keycloak").GET())
			.headers()
			.allValues("Set-Cookie"));
		assertThat(setCookie).contains("tw_session=", "HttpOnly", "SameSite=Lax");
	}

	@Test
	void refusesAChangeWithoutTheCsrfToken() {
		TestSession owner = TestSession.owner(port);
		HttpRequest.Builder change = owner.request("/api/settings/llm-providers")
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(PROVIDER));

		HttpResponse<String> withoutToken = owner.sendWithoutCsrf(change);
		HttpResponse<String> wrongToken = owner.sendWithoutCsrf(owner.request("/api/settings/llm-providers")
			.header("Content-Type", "application/json")
			.header("X-XSRF-TOKEN", "made-up-token")
			.POST(HttpRequest.BodyPublishers.ofString(PROVIDER)));

		assertThat(withoutToken.statusCode()).isEqualTo(403);
		assertThat(wrongToken.statusCode()).isEqualTo(403);
	}

	@Test
	void refusesAWrongPassword() {
		org.assertj.core.api.Assertions
			.assertThatThrownBy(() -> TestSession.login(port, TestInfra.OWNER_EMAIL, "not-the-password-123"))
			.hasMessageContaining("Login refused");
	}

	@Test
	void logsOutOfTheApplicationAndOfKeycloak() {
		TestSession owner = TestSession.login(port, TestInfra.OWNER_EMAIL, TestInfra.OWNER_PASSWORD);

		HttpResponse<String> logout = owner.send(owner.request("/logout").POST(HttpRequest.BodyPublishers.noBody()));

		// The console gets the Keycloak address in the answer and opens it.
		assertThat(logout.statusCode()).isEqualTo(200);
		assertThat(logout.body())
			.startsWith("{\"redirectUrl\":\"" + TestInfra.realmUrl() + "/protocol/openid-connect/logout?")
			.contains("id_token_hint=", "post_logout_redirect_uri=");
		assertThat(owner.send(owner.request("/api/me").GET()).statusCode()).isEqualTo(401);
	}

	@Test
	void refusesASignOutWithoutTheCsrfToken() {
		TestSession owner = TestSession.login(port, TestInfra.OWNER_EMAIL, TestInfra.OWNER_PASSWORD);

		HttpResponse<String> logout = owner
			.sendWithoutCsrf(owner.request("/logout").POST(HttpRequest.BodyPublishers.noBody()));

		assertThat(logout.statusCode()).isEqualTo(403);
		assertThat(owner.send(owner.request("/api/me").GET()).statusCode()).isEqualTo(200);
	}

	@Test
	void keepsTheHealthCheckAndTheInternalGatewayOutsideTheLogin() {
		TestSession browser = anonymous();

		HttpResponse<String> health = browser.send(browser.request("/actuator/health").GET());
		HttpResponse<String> gateway = browser.sendWithoutCsrf(browser.request("/internal/llm/complete")
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("{\"system\":\"s\",\"user\":\"u\",\"maxOutputTokens\":8}")));

		assertThat(health.statusCode()).isEqualTo(200);
		// The gateway answers with its own check, not with a login redirect or a CSRF refusal.
		assertThat(gateway.statusCode()).isEqualTo(401);
		assertThat(gateway.body()).contains("\"code\":\"invalid_session\"");
	}
}
