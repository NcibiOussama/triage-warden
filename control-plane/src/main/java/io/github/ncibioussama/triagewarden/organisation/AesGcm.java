package io.github.ncibioussama.triagewarden.organisation;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AES-256-GCM with a fresh random 12-byte nonce for each encryption, stored in
 * front of the ciphertext. GCM detects any change: a modified value, a wrong
 * key or wrong associated data fails instead of giving wrong text.
 *
 * The associated data (aad) is not secret and not stored; it ties a
 * ciphertext to where it belongs, so it cannot be moved elsewhere.
 */
final class AesGcm {

	static final int KEY_BYTES = 32;

	private static final int NONCE_BYTES = 12;

	private static final int TAG_BITS = 128;

	private static final SecureRandom RANDOM = new SecureRandom();

	private AesGcm() {
	}

	static byte[] encrypt(SecretKey key, byte[] aad, byte[] plain) {
		try {
			byte[] nonce = new byte[NONCE_BYTES];
			RANDOM.nextBytes(nonce);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
			cipher.updateAAD(aad);
			byte[] encrypted = cipher.doFinal(plain);
			return ByteBuffer.allocate(NONCE_BYTES + encrypted.length).put(nonce).put(encrypted).array();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Encryption failed", ex);
		}
	}

	static byte[] decrypt(SecretKey key, byte[] aad, byte[] stored) {
		if (stored.length <= NONCE_BYTES) {
			throw new IllegalStateException("An encrypted value is too short");
		}
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, stored, 0, NONCE_BYTES));
			cipher.updateAAD(aad);
			return cipher.doFinal(stored, NONCE_BYTES, stored.length - NONCE_BYTES);
		}
		catch (GeneralSecurityException ex) {
			// Never the value or the key in the message.
			throw new IllegalStateException("An encrypted value cannot be read: wrong key or modified data", ex);
		}
	}

	static byte[] randomKey() {
		byte[] key = new byte[KEY_BYTES];
		RANDOM.nextBytes(key);
		return key;
	}
}
