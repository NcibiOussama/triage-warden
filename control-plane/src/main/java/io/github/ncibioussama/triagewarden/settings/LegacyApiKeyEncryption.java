package io.github.ncibioussama.triagewarden.settings;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.ncibioussama.triagewarden.organisation.OrganisationCipher;
import io.github.ncibioussama.triagewarden.organisation.Organisations;

/**
 * At startup, moves the API keys saved with the master key only to the key of
 * their organisation: decrypt with the master key, encrypt with the
 * organisation's key. The clear key exists only in memory, for a moment.
 */
@Component
class LegacyApiKeyEncryption implements ApplicationRunner {

	private static final Logger LOG = LoggerFactory.getLogger(LegacyApiKeyEncryption.class);

	private final Organisations organisations;

	private final OrganisationCipher cipher;

	private final SecretCipher legacyCipher;

	private final JdbcTemplate jdbc;

	private final TransactionTemplate transaction;

	LegacyApiKeyEncryption(Organisations organisations, OrganisationCipher cipher, SecretCipher legacyCipher,
			JdbcTemplate jdbc, TransactionTemplate transaction) {
		this.organisations = organisations;
		this.cipher = cipher;
		this.legacyCipher = legacyCipher;
		this.jdbc = jdbc;
		this.transaction = transaction;
	}

	@Override
	public void run(ApplicationArguments arguments) {
		organisations.forEachOrganisation((organisation) -> {
			List<Map<String, Object>> rows = jdbc.queryForList(
					"select id, api_key_ciphertext from llm_provider where api_key_ciphertext is not null "
							+ "and api_key_ciphertext not like ?",
					OrganisationCipher.PREFIX + "%");
			if (rows.isEmpty()) {
				return;
			}
			transaction.executeWithoutResult((status) -> rows.forEach((row) -> jdbc.update(
					"update llm_provider set api_key_ciphertext = ? where id = ?",
					cipher.encrypt(legacyCipher.decrypt((String) row.get("api_key_ciphertext"))), row.get("id"))));
			LOG.info("Moved {} API keys to the key of organisation {}", rows.size(), organisation);
		});
	}
}
