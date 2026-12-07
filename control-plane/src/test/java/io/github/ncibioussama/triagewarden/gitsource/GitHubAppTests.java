package io.github.ncibioussama.triagewarden.gitsource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/** The App's key and its signed token, without a Spring context. */
class GitHubAppTests {

	@Test
	void readsTheKeyAsGitHubGivesItAndSignsAValidToken() throws Exception {
		KeyPair key = rsa();
		// GitHub's download is PKCS#1 ("BEGIN RSA PRIVATE KEY").
		String pem = "-----BEGIN RSA PRIVATE KEY-----\n" // gitleaks:allow (a key made in the test)
				+ Base64.getMimeEncoder().encodeToString(pkcs1(key.getPrivate().getEncoded()))
				+ "\n-----END RSA PRIVATE KEY-----\n";
		GitHubApp app = app(pem);

		String[] jwt = app.appJwt().split("\\.");

		assertThat(app.enabled()).isTrue();
		Signature check = Signature.getInstance("SHA256withRSA");
		check.initVerify(key.getPublic());
		check.update((jwt[0] + "." + jwt[1]).getBytes(StandardCharsets.US_ASCII));
		assertThat(check.verify(Base64.getUrlDecoder().decode(jwt[2]))).isTrue();
		assertThat(new String(Base64.getUrlDecoder().decode(jwt[1]), StandardCharsets.UTF_8)).contains("\"iss\":\"7\"");
	}

	@Test
	void isOffWithoutAKeyAndRefusesABrokenOne() {
		assertThat(app("").enabled()).isFalse();
		assertThatThrownBy(() -> app("-----BEGIN PRIVATE KEY-----\nnot-a-key\n-----END PRIVATE KEY-----"))
			.hasMessageContaining("not a valid RSA private key");
	}

	@Test
	void acceptsOnlyPlainRepositoryNamesAndRefs() {
		assertThat(GitHubApp.REPOSITORY.matcher("acme/api.v2").matches()).isTrue();
		assertThat(GitHubApp.REPOSITORY.matcher("acme/api/../x").matches()).isFalse();
		assertThat(GitHubApp.REPOSITORY.matcher("https://evil/x").matches()).isFalse();
		assertThat(GitHubApp.REF.matcher("release/2.0").matches()).isTrue();
		assertThat(GitHubApp.REF.matcher("main?x=1").matches()).isFalse();
		assertThat(GitHubApp.REF.matcher("a b").matches()).isFalse();
	}

	private static GitHubApp app(String pem) {
		return new GitHubApp("7", "triage-warden", "Iv1.x", "secret", pem, "https://api.github.com",
				"https://github.com", Set.of("codeload.github.com"), JsonMapper.builder().build());
	}

	private static KeyPair rsa() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		return generator.generateKeyPair();
	}

	/** The PKCS#1 key inside a PKCS#8 one: the content of its last OCTET STRING. */
	private static byte[] pkcs1(byte[] pkcs8) {
		int at = 0;
		at = skipHeader(pkcs8, at); // outer SEQUENCE
		at += 3; // version INTEGER 0
		at += 2 + (pkcs8[at + 1] & 0xff); // AlgorithmIdentifier SEQUENCE
		int start = skipHeader(pkcs8, at); // OCTET STRING
		return java.util.Arrays.copyOfRange(pkcs8, start, pkcs8.length);
	}

	private static int skipHeader(byte[] der, int at) {
		int length = der[at + 1] & 0xff;
		return at + 2 + ((length & 0x80) != 0 ? (length & 0x7f) : 0);
	}
}
