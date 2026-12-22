package io.github.lrobles917.servercraft.server;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

/**
 * Looks up a host name's addresses; injectable so the voice chat address logic is tested
 * without DNS.
 */
@FunctionalInterface
public interface HostNameResolver {

    /**
     * @param hostName the name to look up, e.g. {@code name.tun.ply.gg}
     * @return every address the name has, IPv4 and IPv6
     * @throws UnknownHostException when the name cannot be looked up
     */
    List<InetAddress> resolveHostName(String hostName) throws UnknownHostException;

    /**
     * @return the system's resolver
     */
    static HostNameResolver createSystemResolver() {
        return hostName -> List.of(InetAddress.getAllByName(hostName));
    }
}
