package io.github.ncibioussama.triagewarden.gitsource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import io.github.ncibioussama.triagewarden.settings.PrivateAddresses;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Talks to a GitLab server (gitlab.com or the client's own) with an access
 * token the client created there (roadmap B4b).
 *
 * <pre>
 * address typed by the admin ──► HTTPS? public addresses only? (checked again before every call)
 * token ──► /personal_access_tokens/self: active, scopes read_api (+ read_repository) and nothing more
 *       ──► list the projects it can read ──► download one as a zip
 * </pre>
 *
 * A token that could write (scope "api", "write_repository", …) is refused:
 * Triage Warden only reads code, so it must not hold more than that.
 */
@Component
class GitLabClient {

	/** group/subgroup/…/project, as GitLab allows them. */
	static final Pattern PROJECT = Pattern.compile("[A-Za-z0-9_.-]{1,100}(/[A-Za-z0-9_.-]{1,100}){1,19}");

	/** GitLab tokens ("glpat-…" and others): letters, digits, "_", "-" and "." only. */
	static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_.-]{10,255}");

	/** The scope a token needs, and the only ones it may have. */
	static final String REQUIRED_SCOPE = "read_api";

	static final Set<String> ALLOWED_SCOPES = Set.of("read_api", "read_repository");

	private static final int MAX_PAGES = 10;

	private static final int MAX_JSON_BYTES = 5 * 1024 * 1024;

	private final Set<String> allowedPrivateHosts;

	private final JsonMapper json;

	private final HttpClient http;

	/** Who the token belongs to, and when it stops working (null: never). */
	record Account(String login, String type, LocalDate expiresAt) {
	}

	record Project(long id, String fullName, String defaultBranch, boolean isPrivate) {
	}

	GitLabClient(@Value("${triagewarden.gitlab.allowed-private-hosts:}") String allowedPrivateHosts,
			JsonMapper json) {
		this.allowedPrivateHosts = Arrays.stream(allowedPrivateHosts.split(","))
			.map((host) -> host.trim().toLowerCase(Locale.ROOT))
			.filter((host) -> !host.isEmpty())
			.collect(Collectors.toUnmodifiableSet());
		this.json = json;
		// Redirects are never followed by themselves: the token must not travel to another host.
		this.http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}

	/**
	 * Returns the cleaned address of a GitLab server, or refuses it. HTTPS
	 * only, no user name or password inside, and the host must resolve to
	 * public addresses only, unless the platform trusts it in
	 * triagewarden.gitlab.allowed-private-hosts (a GitLab inside the
	 * company's own network).
	 */
	String checkAddress(String raw) {
		URI uri;
		try {
			uri = new URI(raw == null ? "" : raw.trim());
		}
		catch (URISyntaxException ex) {
			throw invalid("gitlab_address_invalid");
		}
		String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
		String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
		String path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceAll("/+$", "");
		if (host.isEmpty() || uri.getRawUserInfo() != null || uri.getRawQuery() != null
				|| uri.getRawFragment() != null || path.contains("..") || path.length() > 100) {
			throw invalid("gitlab_address_invalid");
		}
		boolean trusted = allowedPrivateHosts.contains(host);
		if (!scheme.equals("https") && !(trusted && scheme.equals("http"))) {
			throw invalid("gitlab_address_not_https");
		}
		if (!trusted) {
			requirePublicAddresses(host);
		}
		String port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
		return scheme + "://" + host + port + path;
	}

	/**
	 * Checks the token and says whose it is. It must be active, have
	 * read_api, and nothing that could change anything on GitLab.
	 */
	Account account(String baseUrl, String token) {
		requireToken(token);
		Answer self = call(baseUrl, token, "/personal_access_tokens/self");
		if (self.statusCode() == 404) {
			// GitLab before 15.5 cannot describe a token: its scopes cannot be checked.
			throw invalid("gitlab_too_old");
		}
		JsonNode about = parse(self);
		if (!about.path("active").asBoolean(false) || about.path("revoked").asBoolean(false)) {
			throw invalid("token_invalid");
		}
		Set<String> scopes = new HashSet<>();
		for (JsonNode scope : about.path("scopes")) {
			scopes.add(scope.asString(""));
		}
		if (!scopes.contains(REQUIRED_SCOPE)) {
			throw invalid("token_missing_scope");
		}
		if (!ALLOWED_SCOPES.containsAll(scopes)) {
			throw invalid("token_too_powerful");
		}
		String expires = about.path("expires_at").asString("");
		JsonNode user = parse(call(baseUrl, token, "/user"));
		String login = user.path("username").asString("");
		if (login.isEmpty()) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "gitlab_unreachable");
		}
		return new Account(login, user.path("bot").asBoolean(false) ? "Bot" : "User",
				expires.isEmpty() ? null : LocalDate.parse(expires.substring(0, Math.min(10, expires.length()))));
	}

	/** The projects the token can read the code of (Reporter or more). */
	List<Project> projects(String baseUrl, String token) {
		List<Project> found = new ArrayList<>();
		for (int page = 1; page <= MAX_PAGES; page++) {
			JsonNode list = parse(call(baseUrl, token, "/projects?membership=true&min_access_level=20"
					+ "&archived=false&order_by=last_activity_at&per_page=100&page=" + page));
			for (JsonNode project : list) {
				found.add(project(project));
			}
			if (list.size() < 100) {
				break;
			}
		}
		return found;
	}

	/** One project, if the token can read it. */
	Project project(String baseUrl, String token, String fullName) {
		if (fullName == null || !PROJECT.matcher(fullName).matches() || fullName.contains("..")) {
			throw invalid("repository_invalid");
		}
		Answer response = call(baseUrl, token,
				"/projects/" + URLEncoder.encode(fullName, StandardCharsets.UTF_8));
		if (response.statusCode() == 404 || response.statusCode() == 403) {
			throw new GitException(HttpStatus.NOT_FOUND, "repository_not_found");
		}
		return project(parse(response));
	}

	/** The code of a project at a branch, tag or commit, as a zip. The download stops past maxBytes. */
	byte[] archive(String baseUrl, String token, long projectId, String ref, long maxBytes) {
		if (!GitHubApp.REF.matcher(ref).matches() || ref.contains("..")) {
			throw invalid("ref_invalid");
		}
		HttpRequest request = request(baseUrl, token, "/projects/" + projectId + "/repository/archive.zip?sha="
				+ URLEncoder.encode(ref, StandardCharsets.UTF_8), Duration.ofMinutes(2));
		try {
			HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream in = response.body()) {
				if (response.statusCode() == 404) {
					throw new GitException(HttpStatus.NOT_FOUND, "ref_not_found");
				}
				refuseCommonErrors(response.statusCode());
				if (response.statusCode() != 200) {
					throw new GitException(HttpStatus.BAD_GATEWAY, "gitlab_unreachable");
				}
				return readAtMost(in, maxBytes, "repository_too_large");
			}
		}
		catch (IOException ex) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "gitlab_unreachable");
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new GitException(HttpStatus.BAD_GATEWAY, "gitlab_unreachable");
		}
	}

	private Answer call(String baseUrl, String token, String path) {
		HttpRequest request = request(baseUrl, token, path, Duration.ofSeconds(30));
		try {
			HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream in = response.body()) {
				byte[] body = readAtMost(in, MAX_JSON_BYTES, "gitlab_unreachable");
				return new Answer(response.statusCode(), body);
			}
		}
		catch (IOException ex) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "gitlab_unreachable");
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new GitException(HttpStatus.BAD_GATEWAY, "gitlab_unreachable");
		}
	}

	/** Every call checks the address again: a host name can point somewhere else later. */
	private HttpRequest request(String baseUrl, String token, String path, Duration timeout) {
		requireToken(token);
		String address = checkAddress(baseUrl);
		return HttpRequest.newBuilder(URI.create(address + "/api/v4" + path))
			.timeout(timeout)
			.header("Accept", "application/json")
			.header("PRIVATE-TOKEN", token)
			.GET()
			.build();
	}

	private JsonNode parse(Answer response) {
		refuseCommonErrors(response.statusCode());
		if (response.statusCode() / 100 != 2) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "gitlab_unreachable");
		}
		try {
			return json.readTree(response.body());
		}
		catch (RuntimeException ex) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "gitlab_unreachable");
		}
	}

	private static void refuseCommonErrors(int status) {
		if (status == 401) {
			// Wrong, expired or revoked token.
			throw invalid("token_invalid");
		}
		if (status == 429) {
			throw new GitException(HttpStatus.TOO_MANY_REQUESTS, "gitlab_rate_limited");
		}
	}

	private void requirePublicAddresses(String host) {
		InetAddress[] addresses;
		try {
			addresses = InetAddress.getAllByName(host);
		}
		catch (UnknownHostException ex) {
			throw invalid("gitlab_address_unresolvable");
		}
		if (addresses.length == 0) {
			throw invalid("gitlab_address_unresolvable");
		}
		for (InetAddress address : addresses) {
			if (PrivateAddresses.isPrivate(address)) {
				throw invalid("gitlab_address_private");
			}
		}
	}

	private static byte[] readAtMost(InputStream in, long maxBytes, String tooLarge) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[64 * 1024];
		int read;
		while ((read = in.read(buffer)) != -1) {
			out.write(buffer, 0, read);
			if (out.size() > maxBytes) {
				throw new GitException(HttpStatus.CONTENT_TOO_LARGE, tooLarge);
			}
		}
		return out.toByteArray();
	}

	private static void requireToken(String token) {
		if (token == null || !TOKEN.matcher(token).matches()) {
			throw invalid("token_invalid");
		}
	}

	private static Project project(JsonNode project) {
		return new Project(project.path("id").asLong(), project.path("path_with_namespace").asString(""),
				project.path("default_branch").asString("main"),
				!"public".equals(project.path("visibility").asString("private")));
	}

	private static GitException invalid(String code) {
		return new GitException(HttpStatus.BAD_REQUEST, code);
	}

	/** A finished answer: status and body, read with a size limit. */
	private record Answer(int statusCode, byte[] body) {
	}
}
