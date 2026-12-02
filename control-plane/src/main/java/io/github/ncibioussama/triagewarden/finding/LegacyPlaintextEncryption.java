package io.github.ncibioussama.triagewarden.finding;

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
 * At startup, encrypts the source files and snippets saved before each
 * organisation had its own key. Runs for each organisation in turn, so
 * row-level security keeps every query inside it. After the first run, it
 * finds nothing to do.
 */
@Component
class LegacyPlaintextEncryption implements ApplicationRunner {

	private static final Logger LOG = LoggerFactory.getLogger(LegacyPlaintextEncryption.class);

	/** What to encrypt: written out in full, no SQL is assembled from parts. */
	private record Target(String select, String update) {
	}

	private static final Target SOURCE_FILES = new Target(
			"select id, content as value from source_file where content not like ? limit 200",
			"update source_file set content = ? where id = ?");

	private static final Target SNIPPETS = new Target(
			"select id, snippet as value from finding where snippet is not null and snippet not like ? limit 200",
			"update finding set snippet = ? where id = ?");

	private final Organisations organisations;

	private final OrganisationCipher cipher;

	private final JdbcTemplate jdbc;

	private final TransactionTemplate transaction;

	LegacyPlaintextEncryption(Organisations organisations, OrganisationCipher cipher, JdbcTemplate jdbc,
			TransactionTemplate transaction) {
		this.organisations = organisations;
		this.cipher = cipher;
		this.jdbc = jdbc;
		this.transaction = transaction;
	}

	@Override
	public void run(ApplicationArguments arguments) {
		organisations.forEachOrganisation((organisation) -> {
			int files = encrypt(SOURCE_FILES);
			int snippets = encrypt(SNIPPETS);
			if (files + snippets > 0) {
				LOG.info("Encrypted {} source files and {} snippets with the key of organisation {}", files, snippets,
						organisation);
			}
		});
	}

	/** In batches of 200, until nothing is left in clear. */
	private int encrypt(Target target) {
		int done = 0;
		while (true) {
			List<Map<String, Object>> rows = jdbc.queryForList(target.select(), OrganisationCipher.PREFIX + "%");
			if (rows.isEmpty()) {
				return done;
			}
			transaction.executeWithoutResult((status) -> rows.forEach((row) -> jdbc.update(target.update(),
					cipher.encrypt((String) row.get("value")), row.get("id"))));
			done += rows.size();
		}
	}
}
