package io.github.ncibioussama.triagewarden.settings;

import java.net.InetAddress;
import java.net.UnknownHostException;

import org.springframework.stereotype.Component;

/** Finds the IP addresses of a host name. An interface so tests need no network. */
interface HostResolver {

	InetAddress[] resolve(String host) throws UnknownHostException;

	@Component
	class Dns implements HostResolver {

		@Override
		public InetAddress[] resolve(String host) throws UnknownHostException {
			return InetAddress.getAllByName(host);
		}
	}
}
