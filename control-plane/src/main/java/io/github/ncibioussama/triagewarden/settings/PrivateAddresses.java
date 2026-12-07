package io.github.ncibioussama.triagewarden.settings;

import java.net.Inet6Address;
import java.net.InetAddress;

/**
 * Which IP addresses belong to a private network. The server must not call
 * them for an address a user typed (server-side request forgery): the
 * database, the agent runtime, a cloud metadata service live there.
 *
 * Shared by the LLM provider check and the GitLab connection (roadmap B4b).
 */
public final class PrivateAddresses {

	private PrivateAddresses() {
	}

	public static boolean isPrivate(InetAddress address) {
		if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isLinkLocalAddress()
				|| address.isSiteLocalAddress() || address.isMulticastAddress()) {
			return true;
		}
		byte[] bytes = address.getAddress();
		if (address instanceof Inet6Address) {
			if (isMappedIpv4(bytes)) {
				// ::ffff:10.0.0.1 is 10.0.0.1.
				try {
					return isPrivate(InetAddress.getByAddress(java.util.Arrays.copyOfRange(bytes, 12, 16)));
				}
				catch (java.net.UnknownHostException ex) {
					return true;
				}
			}
			// fc00::/7: unique local addresses, the IPv6 private range.
			return (bytes[0] & 0xfe) == 0xfc;
		}
		// 0.0.0.0/8: "this network".
		if ((bytes[0] & 0xff) == 0) {
			return true;
		}
		// 100.64.0.0/10: shared address space, used inside provider networks.
		return (bytes[0] & 0xff) == 100 && (bytes[1] & 0xc0) == 64;
	}

	private static boolean isMappedIpv4(byte[] bytes) {
		for (int i = 0; i < 10; i++) {
			if (bytes[i] != 0) {
				return false;
			}
		}
		return (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff;
	}
}
