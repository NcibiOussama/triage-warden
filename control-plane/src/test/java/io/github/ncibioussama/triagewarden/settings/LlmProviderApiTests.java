package io.github.ncibioussama.triagewarden.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import io.github.ncibioussama.triagewarden.organisation.OrganisationCipher;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.testsupport.PlatformTest;
import io.github.ncibioussama.triagewarden.testsupport.TestSession;

/** Tests the settings API through real HTTP calls, as the console uses it. */
@PlatformTest
class LlmProviderApiTests {

	/** A made-up key, not a real secret. The comment tells the secret scanner so. */
	private static final String KEY = "gsk_test_key_that_is_secret_9f3a"; // gitleaks:allow

	@TestConfiguration
	static class NoNetwork {

		@Bean
		@Primary
		HostResolver fakeHostResolver() {
			return new FakeHostResolver();
		}
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private LlmProviderRepository repository;

	@Autowired
	private OrganisationCipher cipher;

	@Autowired
	private SecretCipher legacyCipher;

	@Autowired
	private LegacyApiKeyEncryption legacyEncryption;


	/** Logged in through Keycloak as the usual test account. */
	private TestSession session() {
		return TestSession.owner(port);
	}

	@BeforeEach
	void emptyTheTable() {
		asOwner = OrganisationContext.enter(session().organisationId());
		repository.deleteAll();
	}

	/** The test itself reads the database as the owner's organisation (row-level security). */
	private OrganisationContext.Scope asOwner;

	@AfterEach
	void leaveTheOwnersOrganisation() {
		asOwner.close();
	}


	@Test
	void storesTheKeyEncryptedAndNeverReturnsIt() throws Exception {
		HttpResponse<String> created = send("POST", "", provider("Groq", "https://api.groq.com/openai/v1", KEY));

		assertThat(created.statusCode()).isEqualTo(201);
		assertThat(created.body()).doesNotContain(KEY).contains("\"apiKeyLast4\":\"9f3a\"")
			.contains("\"hasApiKey\":true");
		assertThat(send("GET", "", null).body()).doesNotContain(KEY).doesNotContain("iphertext");

		LlmProvider stored = repository.findAll().get(0);
		assertThat(stored.getApiKeyCiphertext()).doesNotContain(KEY);
		assertThat(cipher.decrypt(stored.getApiKeyCiphertext())).isEqualTo(KEY);
	}

	@Test
	void movesAKeySavedWithTheMasterKeyOnlyToTheOrganisationKey() throws Exception {
		send("POST", "", provider("Groq", "https://api.groq.com/openai/v1", KEY));
		LlmProvider stored = repository.findAll().get(0);
		// As saved before each organisation had its own key.
		stored.setApiKey(legacyCipher.encrypt(KEY), "9f3a");
		repository.save(stored);
		assertThat(providers.defaultProvider().orElseThrow().apiKey()).isEqualTo(KEY);

		legacyEncryption.run(new DefaultApplicationArguments());

		String moved = repository.findAll().get(0).getApiKeyCiphertext();
		assertThat(moved).startsWith(OrganisationCipher.PREFIX);
		assertThat(cipher.decrypt(moved)).isEqualTo(KEY);
		assertThat(providers.defaultProvider().orElseThrow().apiKey()).isEqualTo(KEY);
	}

	@Test
	void doesNotHintAtAShortKey() throws Exception {
		HttpResponse<String> created = send("POST", "", provider("Tiny", "https://example.com/v1", "abc123"));

		assertThat(created.body()).contains("\"hasApiKey\":true").contains("\"apiKeyLast4\":null");
	}

	@Test
	void acceptsAProviderWithoutAKey() throws Exception {
		HttpResponse<String> created = send("POST", "", provider("Ollama", "http://ollama.test:11434/v1", ""));

		assertThat(created.statusCode()).isEqualTo(201);
		assertThat(created.body()).contains("\"hasApiKey\":false");
	}

	@Test
	void refusesAnInsideAddress() throws Exception {
		HttpResponse<String> response = send("POST", "", provider("Evil", "https://db.internal.test/v1", KEY));

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body()).contains("\"code\":\"base_url_private_address\"");
		assertThat(repository.count()).isZero();
	}

	@Test
	void keepsTheKeyOnAChangeThatDoesNotTouchTheAddress() throws Exception {
		String id = id(send("POST", "", provider("Groq", "https://api.groq.com/openai/v1", KEY)));

		HttpResponse<String> updated = send("PUT", "/" + id,
				provider("Groq fast", "https://api.groq.com/openai/v1", ""));

		assertThat(updated.statusCode()).isEqualTo(200);
		assertThat(updated.body()).contains("\"name\":\"Groq fast\"").contains("\"apiKeyLast4\":\"9f3a\"");
		assertThat(cipher.decrypt(repository.findAll().get(0).getApiKeyCiphertext())).isEqualTo(KEY);
	}

	@Test
	void refusesToSendAStoredKeyToANewAddress() throws Exception {
		String id = id(send("POST", "", provider("Groq", "https://api.groq.com/openai/v1", KEY)));

		HttpResponse<String> moved = send("PUT", "/" + id, provider("Groq", "https://attacker.test/v1", ""));

		assertThat(moved.statusCode()).isEqualTo(400);
		assertThat(moved.body()).contains("\"code\":\"api_key_required_on_address_change\"");
		assertThat(repository.findAll().get(0).getBaseUrl()).isEqualTo("https://api.groq.com/openai/v1");
	}

	@Test
	void refusesTwoProvidersWithTheSameName() throws Exception {
		send("POST", "", provider("Groq", "https://api.groq.com/openai/v1", KEY));

		HttpResponse<String> second = send("POST", "", provider("groq", "https://example.com/v1", KEY));

		assertThat(second.statusCode()).isEqualTo(409);
		assertThat(second.body()).contains("\"code\":\"name_taken\"");
	}

	@Test
	void keepsExactlyOneDefaultProvider() throws Exception {
		String first = id(send("POST", "", provider("First", "https://one.example.com/v1", KEY)));
		String second = id(send("POST", "", provider("Second", "https://two.example.com/v1", KEY)));
		assertThat(defaultName()).isEqualTo("First");

		send("POST", "/" + second + "/default", null);
		assertThat(defaultName()).isEqualTo("Second");

		assertThat(send("DELETE", "/" + second, null).statusCode()).isEqualTo(204);
		assertThat(defaultName()).isEqualTo("First");
		assertThat(send("DELETE", "/" + first, null).statusCode()).isEqualTo(204);
		assertThat(send("DELETE", "/" + first, null).statusCode()).isEqualTo(404);
	}

	@Test
	void refusesAnIncompleteRequest() throws Exception {
		HttpResponse<String> response = send("POST", "", provider("", "https://example.com/v1", KEY));

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body()).doesNotContain(KEY);
	}

	@Test
	void acceptsOnlyTheOfficialAddressForTheClaudeApi() throws Exception {
		String elsewhere = """
				{"name":"Claude","kind":"ANTHROPIC","baseUrl":"https://example.com","model":"claude-opus-5-5","apiKey":"k"}""";
		String official = elsewhere.replace("https://example.com", "https://api.anthropic.com/");

		HttpResponse<String> refused = send("POST", "", elsewhere);
		HttpResponse<String> accepted = send("POST", "", official);

		assertThat(refused.statusCode()).isEqualTo(400);
		assertThat(refused.body()).contains("\"code\":\"anthropic_address\"");
		assertThat(accepted.statusCode()).isEqualTo(201);
		assertThat(accepted.body()).contains("\"baseUrl\":\"https://api.anthropic.com\"");
	}

	@Autowired
	private LlmProviders providers;

	@Test
	void givesTheDecryptedKeyOnlyThroughTheInternalInterface() throws Exception {
		assertThat(providers.defaultProvider()).isEmpty();
		send("POST", "", provider("Groq", "https://api.groq.com/openai/v1", KEY));

		LlmProviderAccess access = providers.defaultProvider().orElseThrow();

		assertThat(access.apiKey()).isEqualTo(KEY);
		assertThat(access.toString()).doesNotContain(KEY);
		assertThat(providers.find(access.id())).contains(access);
	}

	@Test
	void checksTheAddressAgainWhenAProviderIsUsed() throws Exception {
		send("POST", "", provider("Moved", "https://rebind.test/v1", KEY));
		// The name now points inside the network, as in a DNS rebinding attack.
		FakeHostResolver.privateHosts.add("rebind.test");
		try {
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> providers.defaultProvider())
				.isInstanceOf(LlmProviders.AddressRefusedException.class)
				.hasMessage("base_url_private_address");
		}
		finally {
			FakeHostResolver.privateHosts.clear();
		}
	}

	private String defaultName() {
		return repository.findAll().stream().filter(LlmProvider::isDefault).map(LlmProvider::getName).reduce((a, b) -> {
			throw new AssertionError("more than one default provider");
		}).orElse(null);
	}

	private static String provider(String name, String baseUrl, String apiKey) {
		return """
				{"name":"%s","kind":"OPENAI_COMPATIBLE","baseUrl":"%s","model":"test-model","apiKey":"%s"}"""
			.formatted(name, baseUrl, apiKey);
	}

	private static String id(HttpResponse<String> response) {
		Matcher matcher = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(response.body());
		assertThat(matcher.find()).as("an id in %s", response.body()).isTrue();
		return matcher.group(1);
	}

	private HttpResponse<String> send(String method, String path, String json) throws IOException, InterruptedException {
		HttpRequest.BodyPublisher body = json == null ? HttpRequest.BodyPublishers.noBody()
				: HttpRequest.BodyPublishers.ofString(json);
		return session().send(session().request("/api/settings/llm-providers" + path)
			.header("Content-Type", "application/json")
			.method(method, body));
	}
}
