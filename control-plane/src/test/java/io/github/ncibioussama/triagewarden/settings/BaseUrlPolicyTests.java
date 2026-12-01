package io.github.ncibioussama.triagewarden.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BaseUrlPolicyTests {

	private final BaseUrlPolicy policy = new BaseUrlPolicy(new FakeHostResolver(), "ollama.test, Local-Model.test");

	@Test
	void acceptsAPublicHttpsAddressAndCleansIt() {
		assertThat(policy.check(" https://API.groq.com/openai/v1/ ")).isEqualTo("https://api.groq.com/openai/v1");
		assertThat(policy.check("https://example.com:8443")).isEqualTo("https://example.com:8443");
	}

	@ParameterizedTest
	@CsvSource({
			// Plain HTTP would send the API key in clear text.
			"http://api.groq.com/v1, base_url_not_https",
			"ftp://api.groq.com, base_url_not_https",
			// Not an address at all.
			"'', base_url_invalid", "not a url, base_url_invalid", "https:///v1, base_url_invalid",
			// A user name can hide the real host: https://trusted.com@evil.com
			"https://api.groq.com@evil.test/v1, base_url_invalid",
			"https://api.groq.com/v1?x=1, base_url_invalid",
			// Inside addresses, written directly or behind a name.
			"https://127.0.0.1/v1, base_url_private_address", "https://10.1.2.3/v1, base_url_private_address",
			"https://192.168.1.10/v1, base_url_private_address",
			// The cloud metadata address, a classic SSRF target.
			"https://169.254.169.254/latest, base_url_private_address",
			"https://100.64.0.1/v1, base_url_private_address", "https://[::1]/v1, base_url_private_address",
			"https://[fd00::1]/v1, base_url_private_address",
			"https://db.internal.test/v1, base_url_private_address",
			// One private address among public ones is enough to refuse.
			"https://mixed.test/v1, base_url_private_address", "https://unknown.test/v1, base_url_unresolvable" })
	void refusesDangerousAddresses(String url, String code) {
		assertThatThrownBy(() -> policy.check(url)).isInstanceOf(SettingsException.class).hasMessage(code);
	}

	@Test
	void letsATrustedLocalHostUseHttp() {
		assertThat(policy.check("http://ollama.test:11434/v1")).isEqualTo("http://ollama.test:11434/v1");
		assertThat(policy.check("http://local-model.test/v1")).isEqualTo("http://local-model.test/v1");
	}

	@Test
	void doesNotTrustAHostThatOnlyLooksLikeATrustedOne() {
		assertThatThrownBy(() -> policy.check("http://ollama.test.evil.test/v1")).isInstanceOf(SettingsException.class)
			.hasMessage("base_url_not_https");
	}
}
