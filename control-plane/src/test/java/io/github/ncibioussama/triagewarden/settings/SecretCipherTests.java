package io.github.ncibioussama.triagewarden.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

class SecretCipherTests {

	private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

	private final SecretCipher cipher = new SecretCipher(KEY);

	@Test
	void decryptsWhatItEncrypted() {
		String stored = cipher.encrypt("gsk_example_key_1234");

		assertThat(stored).doesNotContain("gsk_example_key_1234");
		assertThat(cipher.decrypt(stored)).isEqualTo("gsk_example_key_1234");
	}

	@Test
	void encryptsTheSameSecretDifferentlyEachTime() {
		assertThat(cipher.encrypt("same")).isNotEqualTo(cipher.encrypt("same"));
	}

	@Test
	void refusesModifiedData() {
		byte[] bytes = Base64.getDecoder().decode(cipher.encrypt("secret"));
		bytes[bytes.length - 1] ^= 1;
		String tampered = Base64.getEncoder().encodeToString(bytes);

		assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void refusesDataEncryptedWithAnotherKey() {
		byte[] otherKey = new byte[32];
		otherKey[0] = 1;
		SecretCipher other = new SecretCipher(Base64.getEncoder().encodeToString(otherKey));

		assertThatThrownBy(() -> other.decrypt(cipher.encrypt("secret"))).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void refusesToStartWithoutAProperKey() {
		assertThatThrownBy(() -> new SecretCipher("")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new SecretCipher("too-short")).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new SecretCipher(Base64.getEncoder().encodeToString(new byte[16])))
			.isInstanceOf(IllegalStateException.class);
	}
}
