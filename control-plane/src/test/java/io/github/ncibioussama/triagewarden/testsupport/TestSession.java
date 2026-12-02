package io.github.ncibioussama.triagewarden.testsupport;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.CookieStore;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A browser for tests: it keeps cookies, does not follow redirects, and
 * sends the CSRF token back like the console does.
 *
 * {@link #login} goes through the real login: the application redirects to
 * Keycloak, the test fills in the Keycloak login form, and Keycloak sends it
 * back with a code that the application exchanges for tokens.
 */
public final class TestSession {

	private static final Pattern LOGIN_FORM = Pattern.compile("<form[^>]*id=\"kc-form-login\"[^>]*>");

	private static final Pattern ACTION = Pattern.compile("action=\"([^\"]+)\"");

	private static final Map<String, TestSession> OWNERS = new ConcurrentHashMap<>();

	private final String base;

	private String email;

	private final CookieManager cookies = new CookieManager(new LocalhostCookieStore(), CookiePolicy.ACCEPT_ALL);

	/**
	 * Browsers treat http://localhost as a secure address and send "Secure"
	 * cookies to it, and Keycloak marks its cookies Secure on localhost for
	 * that reason. The Java client never sends a Secure cookie over http, so
	 * on localhost (as in CI) the Keycloak login would fail with 400. This
	 * store behaves like a browser: it drops the flag for localhost only.
	 */
	private static final class LocalhostCookieStore implements CookieStore {

		private final CookieStore store = new CookieManager().getCookieStore();

		@Override
		public void add(URI uri, HttpCookie cookie) {
			if (uri != null && ("localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost()))) {
				cookie.setSecure(false);
			}
			store.add(uri, cookie);
		}

		@Override
		public List<HttpCookie> get(URI uri) {
			return store.get(uri);
		}

		@Override
		public List<HttpCookie> getCookies() {
			return store.getCookies();
		}

		@Override
		public List<URI> getURIs() {
			return store.getURIs();
		}

		@Override
		public boolean remove(URI uri, HttpCookie cookie) {
			return store.remove(uri, cookie);
		}

		@Override
		public boolean removeAll() {
			return store.removeAll();
		}
	}

	private final HttpClient http;

	private TestSession(int port) {
		this.base = "http://localhost:" + port;
		this.http = HttpClient.newBuilder().cookieHandler(cookies).followRedirects(HttpClient.Redirect.NEVER).build();
	}

	/** A browser that has not logged in. */
	public static TestSession anonymous(int port) {
		return new TestSession(port);
	}

	/**
	 * The usual test account, logged in once per application port. It owns
	 * the organisation "Test organisation", created on its first login.
	 */
	public static TestSession owner(int port) {
		return OWNERS.computeIfAbsent("owner:" + port, (key) -> {
			TestSession session = login(port, TestInfra.OWNER_EMAIL, TestInfra.OWNER_PASSWORD);
			session.ensureOrganisation("Test organisation");
			return session;
		});
	}

	/** Creates an organisation for this user if they have none yet. */
	public void ensureOrganisation(String name) {
		HttpResponse<String> me = send(request("/api/me").GET());
		if (me.body().contains("\"organisation\":null")) {
			HttpResponse<String> created = send(request("/api/organisations").header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"" + name + "\"}")));
			if (created.statusCode() != 201) {
				throw new IllegalStateException("Could not create the organisation: HTTP " + created.statusCode());
			}
		}
	}

	/** Logs in through the Keycloak login form. */
	public static TestSession login(int port, String email, String password) {
		TestSession session = new TestSession(port);
		session.email = email;
		HttpResponse<String> start = session.send(session.request("/oauth2/authorization/keycloak").GET());
		HttpResponse<String> page = session.get(session.location(start));
		Matcher form = LOGIN_FORM.matcher(page.body());
		if (!form.find()) {
			throw new IllegalStateException("No Keycloak login form: HTTP " + page.statusCode());
		}
		Matcher action = ACTION.matcher(form.group());
		if (!action.find()) {
			throw new IllegalStateException("The Keycloak login form has no action");
		}
		String fields = "username=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password="
				+ URLEncoder.encode(password, StandardCharsets.UTF_8) + "&credentialId=";
		HttpResponse<String> submitted = session.post(action.group(1).replace("&amp;", "&"), fields);
		if (submitted.statusCode() != 302) {
			throw new IllegalStateException("Login refused by Keycloak: HTTP " + submitted.statusCode());
		}
		HttpResponse<String> back = session.get(session.location(submitted));
		if (back.statusCode() != 302) {
			throw new IllegalStateException("The application refused the login: HTTP " + back.statusCode());
		}
		// The first API call sets the CSRF cookie.
		session.send(session.request("/api/me").GET());
		return session;
	}

	private static final Pattern CURRENT_ORGANISATION = Pattern
		.compile("\"organisation\":\\{\"id\":\"([0-9a-f-]{36})\"");

	/** The organisation this user works in now, from /api/me. */
	public UUID organisationId() {
		Matcher matcher = CURRENT_ORGANISATION.matcher(send(request("/api/me").GET()).body());
		if (!matcher.find()) {
			throw new IllegalStateException("This user has no organisation");
		}
		return UUID.fromString(matcher.group(1));
	}

	/** The email this browser logged in with; null if it did not. */
	public String email() {
		return email;
	}

	public HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create(base + path));
	}

	/** Sends a request of the application, with the CSRF token for any change. */
	public HttpResponse<String> send(HttpRequest.Builder request) {
		String token = cookie("XSRF-TOKEN");
		if (token != null) {
			request.header("X-XSRF-TOKEN", token);
		}
		return raw(request.build());
	}

	/** Sends a request exactly as given, without the CSRF header. */
	public HttpResponse<String> sendWithoutCsrf(HttpRequest.Builder request) {
		return raw(request.build());
	}

	public String cookie(String name) {
		return cookies.getCookieStore()
			.get(URI.create(base))
			.stream()
			.filter((cookie) -> cookie.getName().equals(name))
			.map(HttpCookie::getValue)
			.findFirst()
			.orElse(null);
	}

	private HttpResponse<String> get(String url) {
		return raw(HttpRequest.newBuilder(URI.create(url)).GET().build());
	}

	private HttpResponse<String> post(String url, String form) {
		return raw(HttpRequest.newBuilder(URI.create(url))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString(form))
			.build());
	}

	private HttpResponse<String> raw(HttpRequest request) {
		try {
			return http.send(request, HttpResponse.BodyHandlers.ofString());
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	private String location(HttpResponse<?> response) {
		String location = response.headers()
			.firstValue("Location")
			.orElseThrow(() -> new IllegalStateException("No redirect: HTTP " + response.statusCode()));
		return location.startsWith("/") ? base + location : location;
	}
}
