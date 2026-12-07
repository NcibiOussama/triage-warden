package io.github.ncibioussama.triagewarden.gitsource;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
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
import io.github.ncibioussama.triagewarden.finding.ThemeCatalog;
import io.github.ncibioussama.triagewarden.organisation.AuditLog;
import io.github.ncibioussama.triagewarden.organisation.OrganisationCipher;

/**
 * The Git connections of an organisation (roadmap B4a), and the scan of one
 * of their repositories.
 *
 * <pre>
 * Admin: "Connect GitHub" ─► state (10 min, once) ─► GitHub: install the App, pick repositories
 *        ◄── back with installation id + one-time user code + state
 *        state is ours and the user's? the user can see that installation? ─► connection saved
 * Admin: GitLab address + read-only token ─► checked with GitLab ─► token saved, encrypted (B4b)
 * Reviewer: pick a repository ─► download (installation token or GitLab token) ─► scan queue (B2)
 * </pre>
 */
@Service
class GitConnectionService {

	/** The largest repository zip we fetch; the same limit as an uploaded zip. */
	static final long MAX_ZIP_BYTES = 50L * 1024 * 1024;

	private static final SecureRandom RANDOM = new SecureRandom();

	private final GitHubApp github;

	private final GitLabClient gitlab;

	private final OrganisationCipher cipher;

	private final JdbcTemplate jdbc;

	private final Findings findings;

	private final AuditLog audit;

	private final ThemeCatalog themes;

	GitConnectionService(GitHubApp github, GitLabClient gitlab, OrganisationCipher cipher, JdbcTemplate jdbc,
			Findings findings, AuditLog audit, ThemeCatalog themes) {
		this.themes = themes;
		this.github = github;
		this.gitlab = gitlab;
		this.cipher = cipher;
		this.jdbc = jdbc;
		this.findings = findings;
		this.audit = audit;
	}

	/** baseUrl and tokenExpiresAt are for GitLab only; the token itself never leaves the server. */
	record ConnectionView(UUID id, String provider, String accountLogin, String accountType, String baseUrl,
			LocalDate tokenExpiresAt, String createdBy, Instant createdAt) {
	}

	record Overview(boolean githubEnabled, List<ConnectionView> connections) {
	}

	record RepositoryView(UUID connectionId, String provider, String accountLogin, String fullName,
			String defaultBranch, boolean isPrivate) {
	}

	/** A saved connection, as the server needs it to call the Git host. */
	private record Connection(UUID id, String provider, Long installationId, String baseUrl, String tokenEncrypted) {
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
			.filter((connection) -> connection.provider().equals("GITHUB")
					&& connection.accountLogin().equals(cut(installation.accountLogin(), 100)))
			.findFirst()
			.orElseThrow();
	}

	/**
	 * Connects a GitLab account with an access token its admin created on
	 * GitLab. The token is checked with GitLab first (active, read-only), then
	 * stored encrypted with the organisation's key. The same account again
	 * replaces its token.
	 */
	ConnectionView connectGitLab(String baseUrl, String token) {
		String address = gitlab.checkAddress(baseUrl);
		String cleanToken = token == null ? "" : token.strip();
		GitLabClient.Account account = gitlab.account(address, cleanToken);
		jdbc.update("""
				insert into git_connection (id, provider, account_login, account_type, base_url, token_encrypted,
				    token_expires_at, created_by, created_at)
				values (?, 'GITLAB', ?, ?, ?, ?, ?, ?, ?)
				on conflict (organisation_id, base_url, account_login) where provider = 'GITLAB'
				do update set token_encrypted = excluded.token_encrypted, token_expires_at = excluded.token_expires_at,
				    account_type = excluded.account_type, created_by = excluded.created_by, created_at = excluded.created_at""",
				UUID.randomUUID(), cut(account.login(), 100), cut(account.type(), 20), address,
				cipher.encrypt(cleanToken), account.expiresAt() == null ? null : java.sql.Date.valueOf(account.expiresAt()),
				cut(name(), 320), Timestamp.from(Instant.now()));
		audit.record("git.connected", account.login(), Map.of("provider", "GITLAB", "host", URI.create(address).getHost()));
		return connections().stream()
			.filter((connection) -> connection.provider().equals("GITLAB") && address.equals(connection.baseUrl())
					&& connection.accountLogin().equals(cut(account.login(), 100)))
			.findFirst()
			.orElseThrow();
	}

	void disconnect(UUID connectionId) {
		Connection connection = connection(connectionId);
		jdbc.update("delete from git_connection where id = ?", connectionId);
		if (connection.installationId() != null) {
			github.forget(connection.installationId());
		}
		audit.record("git.disconnected", connectionId.toString(), Map.of("provider", connection.provider()));
	}

	/**
	 * The repositories of every connection. A connection its host no longer
	 * accepts (App uninstalled, token expired or revoked) is skipped.
	 */
	List<RepositoryView> repositories() {
		List<RepositoryView> found = new ArrayList<>();
		for (Map<String, Object> row : jdbc.queryForList("""
				select id, provider, installation_id, base_url, token_encrypted, account_login
				from git_connection order by created_at""")) {
			Connection connection = connection(row);
			String login = (String) row.get("account_login");
			try {
				if (connection.provider().equals("GITLAB")) {
					for (GitLabClient.Project project : gitlab.projects(connection.baseUrl(), token(connection))) {
						found.add(new RepositoryView(connection.id(), "GITLAB", login, project.fullName(),
								project.defaultBranch(), project.isPrivate()));
					}
				}
				else {
					for (GitHubApp.Repository repository : github.repositories(connection.installationId())) {
						found.add(new RepositoryView(connection.id(), "GITHUB", login, repository.fullName(),
								repository.defaultBranch(), repository.isPrivate()));
					}
				}
			}
			catch (GitException ex) {
				if (!"installation_gone".equals(ex.code()) && !"token_invalid".equals(ex.code())) {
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
	UUID scan(UUID connectionId, String fullName, String ref, UUID projectId, String theme) {
		// Checked before the download: an unknown theme should not cost one.
		if (theme != null && !theme.isBlank() && themes.find(theme).isEmpty()) {
			throw new GitException(HttpStatus.BAD_REQUEST, "theme_unknown");
		}
		Connection connection = connection(connectionId);
		String name;
		String wanted;
		byte[] archive;
		if (connection.provider().equals("GITLAB")) {
			String token = token(connection);
			GitLabClient.Project project = gitlab.project(connection.baseUrl(), token, fullName);
			wanted = ref == null || ref.isBlank() ? project.defaultBranch() : ref.strip();
			name = project.fullName();
			archive = gitlab.archive(connection.baseUrl(), token, project.id(), wanted, MAX_ZIP_BYTES);
		}
		else {
			GitHubApp.Repository repository = github.repository(connection.installationId(), fullName);
			wanted = ref == null || ref.isBlank() ? repository.defaultBranch() : ref.strip();
			name = repository.fullName();
			archive = github.zipball(connection.installationId(), repository.fullName(), wanted, MAX_ZIP_BYTES);
		}
		byte[] zip = RepositoryArchive.withoutTopFolder(archive);
		if (zip.length < 4 || zip[0] != 'P' || zip[1] != 'K' || zip[2] != 3 || zip[3] != 4) {
			throw new GitException(HttpStatus.BAD_REQUEST, "repository_empty");
		}
		UUID scanId;
		try {
			scanId = findings.scanCode(projectId, name + "@" + wanted, zip, theme);
		}
		catch (IllegalStateException ex) {
			throw new GitException(statusOf(ex.getMessage()), ex.getMessage());
		}
		audit.record("git.scan", name, Map.of("ref", wanted, "bytes", zip.length, "provider", connection.provider()));
		return scanId;
	}

	private List<ConnectionView> connections() {
		return jdbc.query("""
				select id, provider, account_login, account_type, base_url, token_expires_at, created_by, created_at
				from git_connection order by created_at""", (row, n) -> new ConnectionView(
				row.getObject("id", UUID.class), row.getString("provider"), row.getString("account_login"),
				row.getString("account_type"), row.getString("base_url"),
				row.getDate("token_expires_at") == null ? null : row.getDate("token_expires_at").toLocalDate(),
				row.getString("created_by"), row.getTimestamp("created_at").toInstant()));
	}

	/** Row-level security: a connection of another organisation is not found. */
	private Connection connection(UUID connectionId) {
		List<Map<String, Object>> found = jdbc.queryForList("""
				select id, provider, installation_id, base_url, token_encrypted
				from git_connection where id = ?""", connectionId);
		if (found.isEmpty()) {
			throw new GitException(HttpStatus.NOT_FOUND, "connection_not_found");
		}
		return connection(found.get(0));
	}

	private static Connection connection(Map<String, Object> row) {
		Object installation = row.get("installation_id");
		return new Connection((UUID) row.get("id"), (String) row.get("provider"),
				installation == null ? null : ((Number) installation).longValue(), (String) row.get("base_url"),
				(String) row.get("token_encrypted"));
	}

	private String token(Connection connection) {
		return cipher.decrypt(connection.tokenEncrypted());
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
