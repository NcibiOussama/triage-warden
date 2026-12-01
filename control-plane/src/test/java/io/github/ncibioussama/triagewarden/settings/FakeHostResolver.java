package io.github.ncibioussama.triagewarden.settings;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Resolves host names without the network. Names ending in ".internal.test"
 * are private, "unknown.test" does not exist, everything else is public.
 */
class FakeHostResolver implements HostResolver {

	/** Hosts that a test moves to a private address after they were saved. */
	static final java.util.Set<String> privateHosts = java.util.concurrent.ConcurrentHashMap.newKeySet();

	@Override
	public InetAddress[] resolve(String host) throws UnknownHostException {
		if (privateHosts.contains(host)) {
			return new InetAddress[] { address(10, 0, 0, 5) };
		}
		if (host.equals("unknown.test")) {
			throw new UnknownHostException(host);
		}
		if (host.endsWith(".internal.test")) {
			return new InetAddress[] { address(10, 0, 0, 5) };
		}
		if (host.equals("mixed.test")) {
			return new InetAddress[] { address(93, 184, 216, 34), address(127, 0, 0, 1) };
		}
		// A literal IP address resolves to itself, like real DNS code does.
		if (host.matches("[0-9.]+") || host.contains(":")) {
			return InetAddress.getAllByName(host);
		}
		return new InetAddress[] { address(93, 184, 216, 34) };
	}

	private static InetAddress address(int a, int b, int c, int d) throws UnknownHostException {
		return InetAddress.getByAddress(new byte[] { (byte) a, (byte) b, (byte) c, (byte) d });
	}
}
