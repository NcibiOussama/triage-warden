package io.github.ncibioussama.triagewarden.gitsource;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

import io.github.ncibioussama.triagewarden.finding.Findings;
import io.github.ncibioussama.triagewarden.organisation.AuditLog;

/**
 * The Git connections of an organisation (roadmap B4a), and the scan of one
 * of their repositories.
 *
 * <pre>
 * Admin: "Connect GitHub" ─► state (10 min, once) ─► GitHub: install the App, pick repositories
 *        ◄── back with installation id + one-time user code + state
 *        state is ours and the user's? the user can see that installation? ─► connection saved
 * Reviewer: pick a repository ─► download (installation token) ─► scan queue (B2)
 * </pre>
 */
@Service
class GitConnectionService {

	/** The largest repository zip we fetch; the same limit as an uploaded zip. */
	static final long MAX_ZIP_BYTES = 50L * 1024 * 1024;

	private static final SecureRandom RANDOM = new SecureRandom();

	private final GitHubApp github;

	private final JdbcTemplate jdbc;

	private final Findings findings;

	private final AuditLog audit;

	GitConnectionService(GitHubApp github, JdbcTemplate jdbc, Findings findings, AuditLog audit) {
		this.github = github;
		this.jdbc = jdbc;
		this.findings = findings;
		this.audit = audit;
	}

	record ConnectionView(UUID id, String provider, String accountLogin, String accountType, String createdBy,
			Instant createdAt) {
	}

	record Overview(boolean githubEnabled, List<ConnectionView> connections) {
	}

	record RepositoryView(UUID connectionId, String accountLogin, String fullName, String defaultBranch,
			boolean isPrivate) {
	}

	Overview overview() {
		return new Overview(github.enabled(), connections());
	}

	/** Where to send the admin to install the App, with a fresh state. */
	String startInstall() {
		requireGitHub();
		byte[] random = new byte[32];
		RANDOM.nextBytes(random);
		String state = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
		jdbc.update("delete from git_install_state where expires_at < now()");
		jdbc.update("insert into git_install_state (state_hash, user_subject, expires_at) values (?, ?, ?)",
				sha256(state), subject(), Timestamp.from(Instant.now().plusSeconds(600)));
		return github.installUrl(state);
	}

	/**
	 * GitHub sent the admin back. The admin must have pressed "Connect
	 * GitHub" in this organisation less than ten minutes ago (each press is
	 * used once), and the user's own GitHub code must show the installation:
	 * an installation id alone proves nothing.
	 *
	 * When the App asks for the user's authorization during the install,
	 * GitHub does not send our state back; the newest pending press of this
	 * user in this organisation is used then. When it does send one, it must
	 * match.
	 */
	ConnectionView finishInstall(long installationId, String code, String state) {
		requireGitHub();
		if (code == null || code.isBlank()) {
			throw new GitException(HttpStatus.BAD_REQUEST, "install_state_invalid");
		}
		int used = state == null || state.isBlank() ? jdbc.update("""
				delete from git_install_state where state_hash = (
				    select state_hash from git_install_state where user_subject = ? and expires_at > now()
				    order by expires_at desc limit 1)""", subject())
				: jdbc.update("""
						delete from git_install_state where state_hash = ? and user_subject = ? and expires_at > now()""",
						sha256(state), subject());
		if (used != 1) {
			throw new GitException(HttpStatus.BAD_REQUEST, "install_state_invalid");
		}
		GitHubApp.Installation installation = github.userInstallations(code)
			.stream()
			.filter((found) -> found.id() == installationId)
			.findFirst()
			.orElseThrow(() -> new GitException(HttpStatus.FORBIDDEN, "installation_not_yours"));
		jdbc.update("""
				insert into git_connection (id, provider, installation_id, account_login, account_type, created_by, created_at)
				values (?, 'GITHUB', ?, ?, ?, ?, ?)
				on conflict (organisation_id, provider, installation_id) do nothing""", UUID.randomUUID(),
				installation.id(), cut(installation.accountLogin(), 100), cut(installation.accountType(), 20),
				cut(name(), 320), Timestamp.from(Instant.now()));
		audit.record("git.connected", installation.accountLogin(), Map.of("provider", "GITHUB"));
		return connections().stream()
			.filter((connection) -> connection.accountLogin().equals(cut(installation.accountLogin(), 100)))
			.findFirst()
			.orElseThrow();
	}

	void disconnect(UUID connectionId) {
		Long installation = installationOf(connectionId);
		jdbc.update("delete from git_connection where id = ?", connectionId);
		github.forget(installation);
		audit.record("git.disconnected", connectionId.toString(), Map.of("provider", "GITHUB"));
	}

	/** The repositories of every connection; a connection GitHub no longer knows is skipped. */
	List<RepositoryView> repositories() {
		List<RepositoryView> found = new ArrayList<>();
		for (Map<String, Object> row : jdbc.queryForList(
				"select id, installation_id, account_login from git_connection order by created_at")) {
			UUID id = (UUID) row.get("id");
			try {
				for (GitHubApp.Repository repository : github.repositories(((Number) row.get("installation_id")).longValue())) {
					found.add(new RepositoryView(id, (String) row.get("account_login"), repository.fullName(),
							repository.defaultBranch(), repository.isPrivate()));
				}
			}
			catch (GitException ex) {
				if (!"installation_gone".equals(ex.code())) {
					throw ex;
				}
			}
		}
		return found;
	}

	/**
	 * Downloads a repository at a branch (its default one when none is given)
	 * and queues its scan. Returns the id of the new report.
	 */
	UUID scan(UUID connectionId, String fullName, String ref, UUID projectId) {
		long installation = installationOf(connectionId);
		GitHubApp.Repository repository = github.repository(installation, fullName);
		String wanted = ref == null || ref.isBlank() ? repository.defaultBranch() : ref.strip();
		byte[] zip = RepositoryArchive.withoutTopFolder(github.zipball(installation, repository.fullName(), wanted,
				MAX_ZIP_BYTES));
		if (zip.length < 4 || zip[0] != 'P' || zip[1] != 'K' || zip[2] != 3 || zip[3] != 4) {
			throw new GitException(HttpStatus.BAD_REQUEST, "repository_empty");
		}
		UUID scanId;
		try {
			scanId = findings.scanCode(projectId, repository.fullName() + "@" + wanted, zip);
		}
		catch (IllegalStateException ex) {
			throw new GitException(statusOf(ex.getMessage()), ex.getMessage());
		}
		audit.record("git.scan", repository.fullName(), Map.of("ref", wanted, "bytes", zip.length));
		return scanId;
	}

	private List<ConnectionView> connections() {
		return jdbc.query("""
				select id, provider, account_login, account_type, created_by, created_at
				from git_connection order by created_at""", (row, n) -> new ConnectionView(
				row.getObject("id", UUID.class), row.getString("provider"), row.getString("account_login"),
				row.getString("account_type"), row.getString("created_by"),
				row.getTimestamp("created_at").toInstant()));
	}

	/** Row-level security: a connection of another organisation is not found. */
	private long installationOf(UUID connectionId) {
		List<Long> found = jdbc.queryForList("select installation_id from git_connection where id = ?", Long.class,
				connectionId);
		if (found.isEmpty()) {
			throw new GitException(HttpStatus.NOT_FOUND, "connection_not_found");
		}
		return found.get(0);
	}

	private void requireGitHub() {
		if (!github.enabled()) {
			throw new GitException(HttpStatus.SERVICE_UNAVAILABLE, "github_disabled");
		}
	}

	private static HttpStatus statusOf(String code) {
		return switch (code) {
			case "too_many_scans" -> HttpStatus.TOO_MANY_REQUESTS;
			case "scanning_disabled" -> HttpStatus.SERVICE_UNAVAILABLE;
			case "project_not_found" -> HttpStatus.NOT_FOUND;
			default -> HttpStatus.BAD_REQUEST;
		};
	}

	private static String subject() {
		if (SecurityContextHolder.getContext().getAuthentication() != null
				&& SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof OidcUser user) {
			return user.getSubject();
		}
		throw new GitException(HttpStatus.UNAUTHORIZED, "not_signed_in");
	}

	private static String name() {
		if (SecurityContextHolder.getContext().getAuthentication() != null
				&& SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof OidcUser user) {
			return user.getEmail() != null ? user.getEmail() : user.getPreferredUsername();
		}
		return "unknown";
	}

	private static String cut(String value, int max) {
		String text = value == null ? "" : value;
		return text.length() <= max ? text : text.substring(0, max);
	}

	private static String sha256(String value) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}
}
