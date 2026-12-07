package io.github.ncibioussama.triagewarden.gitsource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Talks to GitHub as our GitHub App (roadmap B4a).
 *
 * <pre>
 * App private key ──signs──► JWT (10 min) ──► installation token (1 h, contents: read)
 *                                                  │
 *                                                  ├─► list the repositories the client picked
 *                                                  └─► download one as a zip
 * </pre>
 *
 * Nothing GitHub gives us is stored: tokens live in memory until they expire.
 * The App's key and secret come from the environment, never from Git.
 */
@Component
class GitHubApp {

	/** owner/name, as GitHub allows them. */
	static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}");

	/** A branch, tag or commit: no "..", no spaces, no control characters. */
	static final Pattern REF = Pattern.compile("[A-Za-z0-9._/-]{1,200}");

	private static final int MAX_PAGES = 10;

	private final String appId;

	private final String slug;

	private final String clientId;

	private final String clientSecret;

	private final PrivateKey key;

	private final URI api;

	private final URI web;

	private final Set<String> downloadHosts;

	private final JsonMapper json;

	private final HttpClient http;

	private final Map<Long, Token> tokens = new ConcurrentHashMap<>();

	private record Token(String value, Instant expiresAt) {
	}

	/** An installation of the App: the GitHub account that installed it. */
	record Installation(long id, String accountLogin, String accountType) {
	}

	record Repository(String fullName, String defaultBranch, boolean isPrivate) {
	}

	GitHubApp(@Value("${triagewarden.github.app-id:}") String appId,
			@Value("${triagewarden.github.app-slug:}") String slug,
			@Value("${triagewarden.github.client-id:}") String clientId,
			@Value("${triagewarden.github.client-secret:}") String clientSecret,
			@Value("${triagewarden.github.private-key:}") String privateKey,
			@Value("${triagewarden.github.api-url:https://api.github.com}") String api,
			@Value("${triagewarden.github.web-url:https://github.com}") String web,
			@Value("${triagewarden.github.download-hosts:codeload.github.com}") Set<String> downloadHosts,
			JsonMapper json) {
		this.appId = appId.strip();
		this.slug = slug.strip();
		this.clientId = clientId.strip();
		this.clientSecret = clientSecret.strip();
		this.key = privateKey.isBlank() ? null : readKey(privateKey);
		this.api = URI.create(api.endsWith("/") ? api.substring(0, api.length() - 1) : api);
		this.web = URI.create(web.endsWith("/") ? web.substring(0, web.length() - 1) : web);
		this.downloadHosts = downloadHosts;
		this.json = json;
		// Redirects are never followed by themselves: a token must not travel to another host.
		this.http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}

	/** Whether the platform has a GitHub App configured. */
	boolean enabled() {
		return !appId.isEmpty() && !slug.isEmpty() && !clientId.isEmpty() && !clientSecret.isEmpty() && key != null;
	}

	/** Where the console sends the user to install the App; GitHub sends them back with the state. */
	String installUrl(String state) {
		return web + "/apps/" + URLEncoder.encode(slug, StandardCharsets.UTF_8) + "/installations/new?state="
				+ URLEncoder.encode(state, StandardCharsets.UTF_8);
	}

	/**
	 * The installations the user who came back from GitHub can see. GitHub
	 * gives a one-time code for that user; asking with it proves the
	 * installation is theirs, not just an id typed in an address.
	 */
	List<Installation> userInstallations(String code) {
		JsonNode token = send(HttpRequest.newBuilder(URI.create(web + "/login/oauth/access_token"))
			.header("Accept", "application/json")
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString("client_id=" + form(clientId) + "&client_secret="
					+ form(clientSecret) + "&code=" + form(code))));
		String userToken = token.path("access_token").asString("");
		if (userToken.isEmpty()) {
			throw new GitException(HttpStatus.BAD_REQUEST, "github_code_invalid");
		}
		List<Installation> found = new ArrayList<>();
		for (int page = 1; page <= MAX_PAGES; page++) {
			JsonNode body = send(get("/user/installations?per_page=100&page=" + page, "Bearer " + userToken));
			JsonNode list = body.path("installations");
			for (JsonNode installation : list) {
				found.add(new Installation(installation.path("id").asLong(),
						installation.path("account").path("login").asString(""),
						installation.path("account").path("type").asString("")));
			}
			if (list.size() < 100) {
				break;
			}
		}
		return found;
	}

	/** The repositories the client gave the installation access to. */
	List<Repository> repositories(long installationId) {
		List<Repository> found = new ArrayList<>();
		for (int page = 1; page <= MAX_PAGES; page++) {
			JsonNode body = send(get("/installation/repositories?per_page=100&page=" + page,
					"Bearer " + installationToken(installationId)));
			JsonNode list = body.path("repositories");
			for (JsonNode repository : list) {
				found.add(repository(repository));
			}
			if (list.size() < 100) {
				break;
			}
		}
		return found;
	}

	/** One repository, if the installation can read it. */
	Repository repository(long installationId, String fullName) {
		requireName(fullName);
		HttpResponse<String> response = call(get("/repos/" + fullName, "Bearer " + installationToken(installationId)));
		if (response.statusCode() == 404 || response.statusCode() == 403) {
			throw new GitException(HttpStatus.NOT_FOUND, "repository_not_found");
		}
		return repository(parse(response));
	}

	/**
	 * The code of a repository at a branch, tag or commit, as a zip. GitHub
	 * answers with a redirect to its download host, followed only if it is one
	 * we expect. The download stops past maxBytes.
	 */
	byte[] zipball(long installationId, String fullName, String ref, long maxBytes) {
		requireName(fullName);
		if (!REF.matcher(ref).matches() || ref.contains("..")) {
			throw new GitException(HttpStatus.BAD_REQUEST, "ref_invalid");
		}
		HttpResponse<String> redirect = call(get("/repos/" + fullName + "/zipball/" + ref,
				"Bearer " + installationToken(installationId)));
		if (redirect.statusCode() == 404) {
			throw new GitException(HttpStatus.NOT_FOUND, "ref_not_found");
		}
		String location = redirect.headers().firstValue("Location").orElse("");
		if (redirect.statusCode() / 100 != 3 || location.isEmpty()) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
		}
		URI target = api.resolve(location);
		if (target.getHost() == null || !(downloadHosts.contains(target.getHost())
				|| target.getHost().equals(api.getHost())) || !(target.getScheme().equals("https")
						|| target.getScheme().equals(api.getScheme()))) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
		}
		// The download address carries its own short-lived token: ours is not sent there.
		HttpRequest download = HttpRequest.newBuilder(target).timeout(Duration.ofMinutes(2)).GET().build();
		try {
			HttpResponse<InputStream> response = http.send(download, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream in = response.body()) {
				if (response.statusCode() != 200) {
					throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
				}
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				byte[] buffer = new byte[64 * 1024];
				int read;
				while ((read = in.read(buffer)) != -1) {
					out.write(buffer, 0, read);
					if (out.size() > maxBytes) {
						throw new GitException(HttpStatus.CONTENT_TOO_LARGE, "repository_too_large");
					}
				}
				return out.toByteArray();
			}
		}
		catch (IOException ex) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
		}
	}

	/** Forgets the token of an installation that was disconnected. */
	void forget(long installationId) {
		tokens.remove(installationId);
	}

	/**
	 * A short-lived token for one installation, read-only on the contents.
	 * Kept in memory until five minutes before it expires.
	 */
	private String installationToken(long installationId) {
		Token cached = tokens.get(installationId);
		if (cached != null && cached.expiresAt().isAfter(Instant.now().plusSeconds(300))) {
			return cached.value();
		}
		HttpResponse<String> response = call(HttpRequest.newBuilder(URI.create(api + "/app/installations/"
				+ installationId + "/access_tokens"))
			.timeout(Duration.ofSeconds(30))
			.header("Accept", "application/vnd.github+json")
			.header("Authorization", "Bearer " + appJwt())
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("{\"permissions\":{\"contents\":\"read\",\"metadata\":\"read\"}}")));
		if (response.statusCode() == 404) {
			// The client uninstalled the App on GitHub.
			throw new GitException(HttpStatus.CONFLICT, "installation_gone");
		}
		JsonNode body = parse(response);
		Token token = new Token(body.path("token").asString(""),
				Instant.parse(body.path("expires_at").asString(Instant.now().plusSeconds(600).toString())));
		if (token.value().isEmpty()) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
		}
		tokens.put(installationId, token);
		return token.value();
	}

	/** The App proves who it is with a JSON Web Token signed by its private key (RS256, 9 minutes). */
	String appJwt() {
		long now = Instant.now().getEpochSecond();
		Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
		String header = base64.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
		// Issued a minute in the past, in case the clocks differ a little.
		String payload = base64.encodeToString(("{\"iat\":" + (now - 60) + ",\"exp\":" + (now + 540) + ",\"iss\":\""
				+ appId.replaceAll("[^0-9A-Za-z.]", "") + "\"}").getBytes(StandardCharsets.UTF_8));
		try {
			Signature signature = Signature.getInstance("SHA256withRSA");
			signature.initSign(key);
			signature.update((header + "." + payload).getBytes(StandardCharsets.US_ASCII));
			return header + "." + payload + "." + base64.encodeToString(signature.sign());
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Cannot sign the GitHub App token", ex);
		}
	}

	private HttpRequest.Builder get(String path, String authorization) {
		return HttpRequest.newBuilder(URI.create(api + path))
			.timeout(Duration.ofSeconds(30))
			.header("Accept", "application/vnd.github+json")
			.header("X-GitHub-Api-Version", "2022-11-28")
			.header("Authorization", authorization)
			.GET();
	}

	private JsonNode send(HttpRequest.Builder request) {
		return parse(call(request));
	}

	private HttpResponse<String> call(HttpRequest.Builder request) {
		try {
			return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
		}
		catch (IOException ex) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
		}
	}

	private JsonNode parse(HttpResponse<String> response) {
		if (response.statusCode() / 100 != 2) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
		}
		try {
			return json.readTree(response.body());
		}
		catch (RuntimeException ex) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "github_unreachable");
		}
	}

	private static Repository repository(JsonNode repository) {
		return new Repository(repository.path("full_name").asString(""),
				repository.path("default_branch").asString("main"), repository.path("private").asBoolean(true));
	}

	private static void requireName(String fullName) {
		if (fullName == null || !REPOSITORY.matcher(fullName).matches() || fullName.contains("..")) {
			throw new GitException(HttpStatus.BAD_REQUEST, "repository_invalid");
		}
	}

	private static String form(String value) {
		return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
	}

	/**
	 * The App's private key, as GitHub gives it ("BEGIN RSA PRIVATE KEY",
	 * PKCS#1) or converted to PKCS#8. "\n" written as two characters (as in an
	 * environment variable) is accepted too.
	 */
	static PrivateKey readKey(String pem) {
		String text = pem.replace("\\n", "\n");
		boolean pkcs1 = text.contains("BEGIN RSA PRIVATE KEY");
		String base64 = text.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
		try {
			byte[] der = Base64.getDecoder().decode(base64);
			if (pkcs1) {
				der = pkcs1ToPkcs8(der);
			}
			return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
		}
		catch (IllegalArgumentException | GeneralSecurityException ex) {
			throw new IllegalStateException("triagewarden.github.private-key is not a valid RSA private key");
		}
	}

	/** Wraps a PKCS#1 RSA key in the PKCS#8 structure Java reads. */
	private static byte[] pkcs1ToPkcs8(byte[] pkcs1) {
		byte[] version = { 0x02, 0x01, 0x00 };
		// AlgorithmIdentifier: rsaEncryption (1.2.840.113549.1.1.1) with NULL parameters.
		byte[] algorithm = { 0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01,
				0x01, 0x01, 0x05, 0x00 };
		byte[] octets = der(0x04, pkcs1);
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.writeBytes(version);
		body.writeBytes(algorithm);
		body.writeBytes(octets);
		return der(0x30, body.toByteArray());
	}

	private static byte[] der(int tag, byte[] content) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(tag);
		int length = content.length;
		if (length < 0x80) {
			out.write(length);
		}
		else {
			int bytes = length > 0xffffff ? 4 : length > 0xffff ? 3 : length > 0xff ? 2 : 1;
			out.write(0x80 | bytes);
			for (int i = bytes - 1; i >= 0; i--) {
				out.write((length >> (8 * i)) & 0xff);
			}
		}
		out.writeBytes(content);
		return out.toByteArray();
	}
}
