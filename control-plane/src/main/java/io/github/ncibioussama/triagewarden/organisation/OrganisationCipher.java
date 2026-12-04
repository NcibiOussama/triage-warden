package io.github.ncibioussama.triagewarden.organisation;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * Encrypts and decrypts the data of the current organisation with its own
 * key. A value is tied to its organisation: copied into another
 * organisation's row, it does not decrypt.
 *
 * Stored form: "twenc1:" followed by base64 of nonce, ciphertext and tag.
 */
@Component
public class OrganisationCipher {

	/** Marks an encrypted value; "1" is the format, to allow a new one later. */
	public static final String PREFIX = "twenc1:";

	private final OrganisationKeys keys;

	OrganisationCipher(OrganisationKeys keys) {
		this.keys = keys;
	}

	public String encrypt(String plain) {
		UUID organisation = currentOrganisation();
		byte[] encrypted = AesGcm.encrypt(keys.forEncryption(organisation), aad(organisation),
				plain.getBytes(StandardCharsets.UTF_8));
		return PREFIX + Base64.getEncoder().encodeToString(encrypted);
	}

	public String decrypt(String stored) {
		if (!isEncrypted(stored)) {
			throw new IllegalStateException("This value is not encrypted");
		}
		UUID organisation = currentOrganisation();
		byte[] bytes = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
		return new String(AesGcm.decrypt(keys.forDecryption(organisation), aad(organisation), bytes),
				StandardCharsets.UTF_8);
	}

	/** The same protection for binary data, such as a zip of source code. */
	public byte[] encryptBytes(byte[] plain) {
		UUID organisation = currentOrganisation();
		return AesGcm.encrypt(keys.forEncryption(organisation), aad(organisation), plain);
	}

	public byte[] decryptBytes(byte[] stored) {
		UUID organisation = currentOrganisation();
		return AesGcm.decrypt(keys.forDecryption(organisation), aad(organisation), stored);
	}

	public static boolean isEncrypted(String value) {
		return value != null && value.startsWith(PREFIX);
	}

	/** Drops the organisation's key from memory, after the key row was deleted. */
	public void forgetKey(UUID organisationId) {
		keys.forget(organisationId);
	}

	private static UUID currentOrganisation() {
		return OrganisationContext.current()
			.orElseThrow(() -> new IllegalStateException("Encryption needs a current organisation"));
	}

	private static byte[] aad(UUID organisationId) {
		return ("organisation-data:" + organisationId).getBytes(StandardCharsets.UTF_8);
	}
}
