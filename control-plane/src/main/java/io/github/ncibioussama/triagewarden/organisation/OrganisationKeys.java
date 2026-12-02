package io.github.ncibioussama.triagewarden.organisation;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The data key of each organisation ("envelope encryption"):
 *
 *     master key (TRIAGEWARDEN_SECRETS_KEY, never in the database)
 *         wraps the data key of each organisation (table organisation_key)
 *             which encrypts that organisation's data
 *
 * A data key is made the first time an organisation encrypts something. Keys
 * are kept in memory after first use, to avoid a query for each value.
 */
@Component
class OrganisationKeys {

	private final SecretKey master;

	private final JdbcTemplate jdbc;

	private final DataSource dataSource;

	private final Map<UUID, SecretKey> unwrapped = new ConcurrentHashMap<>();

	OrganisationKeys(@Value("${triagewarden.secrets-key}") String base64MasterKey, JdbcTemplate jdbc,
			DataSource dataSource) {
		this.master = masterKey(base64MasterKey);
		this.jdbc = jdbc;
		this.dataSource = dataSource;
	}

	/** The key of the current organisation, made now if it has none yet. */
	SecretKey forEncryption(UUID organisationId) {
		return existing(organisationId).orElseGet(() -> create(organisationId));
	}

	/** The key of the current organisation; without one, nothing of it can be read. */
	SecretKey forDecryption(UUID organisationId) {
		return existing(organisationId)
			.orElseThrow(() -> new IllegalStateException("This organisation has no data key: its data is unreadable"));
	}

	/** Drops a key from memory, after its row was deleted. */
	void forget(UUID organisationId) {
		unwrapped.remove(organisationId);
	}

	private Optional<SecretKey> existing(UUID organisationId) {
		SecretKey cached = unwrapped.get(organisationId);
		if (cached != null) {
			return Optional.of(cached);
		}
		// Row-level security: only the current organisation's row is visible.
		List<String> rows = jdbc.queryForList("select wrapped_key from organisation_key where organisation_id = ?",
				String.class, organisationId);
		if (rows.isEmpty()) {
			return Optional.empty();
		}
		SecretKey key = unwrap(organisationId, rows.get(0));
		unwrapped.put(organisationId, key);
		return Optional.of(key);
	}

	/**
	 * On a connection of its own, outside the current transaction, committed
	 * at once: if the work that needed the key fails and rolls back, the key
	 * stays, so nothing is ever encrypted with a key that was not saved. The
	 * connection comes from the same pool, so it works for the same
	 * organisation (row-level security).
	 */
	private SecretKey create(UUID organisationId) {
		String wrapped = wrap(organisationId, AesGcm.randomKey());
		try (Connection connection = dataSource.getConnection();
				PreparedStatement insert = connection.prepareStatement(
						"insert into organisation_key (organisation_id, wrapped_key, created_at) values (?, ?, now()) "
								+ "on conflict (organisation_id) do nothing")) {
			connection.setAutoCommit(true);
			insert.setObject(1, organisationId);
			insert.setString(2, wrapped);
			insert.executeUpdate();
		}
		catch (SQLException ex) {
			throw new IllegalStateException("The data key of the organisation could not be saved", ex);
		}
		// Another request may have made it first: use whatever was saved.
		return existing(organisationId)
			.orElseThrow(() -> new IllegalStateException("The data key of the organisation could not be saved"));
	}

	private String wrap(UUID organisationId, byte[] key) {
		return Base64.getEncoder().encodeToString(AesGcm.encrypt(master, aad(organisationId), key));
	}

	private SecretKey unwrap(UUID organisationId, String wrapped) {
		byte[] key = AesGcm.decrypt(master, aad(organisationId), Base64.getDecoder().decode(wrapped));
		return new SecretKeySpec(key, "AES");
	}

	/** A wrapped key opens only for its own organisation. */
	private static byte[] aad(UUID organisationId) {
		return ("organisation-key:" + organisationId).getBytes(StandardCharsets.UTF_8);
	}

	private static SecretKey masterKey(String base64) {
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(base64.trim());
		}
		catch (IllegalArgumentException ex) {
			bytes = new byte[0];
		}
		if (bytes.length != AesGcm.KEY_BYTES) {
			// The message never contains the key itself.
			throw new IllegalStateException(
					"TRIAGEWARDEN_SECRETS_KEY must be 32 random bytes in base64. Generate one with: openssl rand -base64 32");
		}
		return new SecretKeySpec(bytes, "AES");
	}
}
