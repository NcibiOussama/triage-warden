package io.github.ncibioussama.triagewarden.organisation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;

class AesGcmTests {

	private final SecretKey key = new SecretKeySpec(AesGcm.randomKey(), "AES");

	private final byte[] aad = "organisation-data:a".getBytes(StandardCharsets.UTF_8);

	private final byte[] text = "String query = \"select * from users where id = \" + id;"
		.getBytes(StandardCharsets.UTF_8);

	@Test
	void decryptsWhatItEncrypted() {
		assertThat(AesGcm.decrypt(key, aad, AesGcm.encrypt(key, aad, text))).isEqualTo(text);
	}

	@Test
	void givesADifferentCiphertextEachTime() {
		assertThat(AesGcm.encrypt(key, aad, text)).isNotEqualTo(AesGcm.encrypt(key, aad, text));
	}

	@Test
	void refusesAnotherKey() {
		byte[] encrypted = AesGcm.encrypt(key, aad, text);
		SecretKey other = new SecretKeySpec(AesGcm.randomKey(), "AES");

		assertThatThrownBy(() -> AesGcm.decrypt(other, aad, encrypted)).isInstanceOf(IllegalStateException.class)
			.hasMessageNotContaining("select");
	}

	@Test
	void refusesAValueMovedToAnotherOrganisation() {
		byte[] encrypted = AesGcm.encrypt(key, aad, text);
		byte[] otherPlace = "organisation-data:b".getBytes(StandardCharsets.UTF_8);

		assertThatThrownBy(() -> AesGcm.decrypt(key, otherPlace, encrypted)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void refusesAModifiedValue() {
		byte[] encrypted = AesGcm.encrypt(key, aad, text);
		encrypted[encrypted.length - 1] ^= 1;

		assertThatThrownBy(() -> AesGcm.decrypt(key, aad, encrypted)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> AesGcm.decrypt(key, aad, new byte[5])).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void makesA256BitKey() {
		assertThat(AesGcm.randomKey()).hasSize(32).isNotEqualTo(AesGcm.randomKey());
	}
}
