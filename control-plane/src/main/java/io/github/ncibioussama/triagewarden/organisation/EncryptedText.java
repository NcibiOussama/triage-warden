package io.github.ncibioussama.triagewarden.organisation;

import org.springframework.stereotype.Component;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * For an entity field: {@code @Convert(converter = EncryptedText.class)}.
 * The field is encrypted with the organisation's key on its way to the
 * database and decrypted on its way back, so the code works with plain text
 * and the database holds only ciphertext.
 *
 * A value written before encryption existed is read as it is; it is
 * encrypted at the next start of the application (see the legacy encryption
 * runners).
 */
@Component
@Converter
public class EncryptedText implements AttributeConverter<String, String> {

	private final OrganisationCipher cipher;

	EncryptedText(OrganisationCipher cipher) {
		this.cipher = cipher;
	}

	@Override
	public String convertToDatabaseColumn(String plain) {
		return plain == null ? null : cipher.encrypt(plain);
	}

	@Override
	public String convertToEntityAttribute(String stored) {
		if (stored == null || !OrganisationCipher.isEncrypted(stored)) {
			return stored;
		}
		return cipher.decrypt(stored);
	}
}
