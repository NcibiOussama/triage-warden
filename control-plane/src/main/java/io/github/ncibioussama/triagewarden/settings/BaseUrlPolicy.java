package io.github.ncibioussama.triagewarden.settings;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Decides whether the server may call an address typed by a user.
 *
 * Without this check, a user could make the server call its own network: the
 * database, the agent runtime, a cloud metadata service. This attack is called
 * server-side request forgery (SSRF). The rules:
 *
 * - HTTPS only, so the API key is never sent in clear text;
 * - no user name or password inside the address;
 * - the host must resolve to public addresses only.
 *
 * A host listed in triagewarden.llm.allowed-insecure-hosts skips the HTTPS and
 * public-address rules. It is how an administrator trusts a local model server.
 *
 * The same check must run again right before each call, because a host name
 * can resolve to a different address later (DNS rebinding).
 */
@Component
class BaseUrlPolicy {

	private final HostResolver resolver;

	private final Set<String> allowedInsecureHosts;

	BaseUrlPolicy(HostResolver resolver,
			@Value("${triagewarden.llm.allowed-insecure-hosts:}") String allowedInsecureHosts) {
		this.resolver = resolver;
		this.allowedInsecureHosts = Arrays.stream(allowedInsecureHosts.split(","))
			.map((host) -> host.trim().toLowerCase(Locale.ROOT))
			.filter((host) -> !host.isEmpty())
			.collect(Collectors.toUnmodifiableSet());
	}

	/** Returns the cleaned address, or throws a {@link SettingsException}. */
	String check(String raw) {
		URI uri = parse(raw);
		String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
		String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
		if (host.isEmpty() || uri.getRawUserInfo() != null || uri.getRawQuery() != null
				|| uri.getRawFragment() != null) {
			throw SettingsException.invalid("base_url_invalid");
		}
		boolean trusted = allowedInsecureHosts.contains(host);
		if (!scheme.equals("https") && !(trusted && scheme.equals("http"))) {
			throw SettingsException.invalid("base_url_not_https");
		}
		if (!trusted) {
			requirePublicAddresses(host);
		}
		String path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceAll("/+$", "");
		String port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
		return scheme + "://" + host + port + path;
	}

	private static URI parse(String raw) {
		try {
			return new URI(raw == null ? "" : raw.trim());
		}
		catch (URISyntaxException ex) {
			throw SettingsException.invalid("base_url_invalid");
		}
	}

	private void requirePublicAddresses(String host) {
		InetAddress[] addresses;
		try {
			addresses = resolver.resolve(host);
		}
		catch (UnknownHostException ex) {
			throw SettingsException.invalid("base_url_unresolvable");
		}
		if (addresses.length == 0) {
			throw SettingsException.invalid("base_url_unresolvable");
		}
		for (InetAddress address : addresses) {
			if (isPrivate(address)) {
				throw SettingsException.invalid("base_url_private_address");
			}
		}
	}

	private static boolean isPrivate(InetAddress address) {
		if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isLinkLocalAddress()
				|| address.isSiteLocalAddress() || address.isMulticastAddress()) {
			return true;
		}
		byte[] bytes = address.getAddress();
		if (address instanceof Inet6Address) {
			// fc00::/7: unique local addresses, the IPv6 private range.
			return (bytes[0] & 0xfe) == 0xfc;
		}
		// 100.64.0.0/10: shared address space, used inside provider networks.
		return (bytes[0] & 0xff) == 100 && (bytes[1] & 0xc0) == 64;
	}
}
