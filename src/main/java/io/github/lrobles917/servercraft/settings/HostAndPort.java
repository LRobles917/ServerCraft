package io.github.lrobles917.servercraft.settings;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A network address as the owner types it: a host name or IPv4 address, then a colon
 * and a port, e.g. {@code name.tun.ply.gg:49253}. Used for the voice chat tunnel, whose
 * port is part of the address.
 *
 * @param host the host name or IPv4 address, without the port
 * @param port the port, 1 to 65535
 */
public record HostAndPort(String host, int port) {

    /**
     * A DNS host name (letters, digits and hyphens between dots) or an IPv4 address,
     * optionally followed by a trailing dot.
     */
    public static final Pattern HOST_NAME_PATTERN = Pattern.compile(
            "(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)*"
                    + "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.?");

    private static final Pattern HOST_AND_PORT_PATTERN = Pattern.compile("(.+):([0-9]{1,5})");

    public HostAndPort {
        Objects.requireNonNull(host, "host");
        if (!HOST_NAME_PATTERN.matcher(host).matches()) {
            throw new IllegalArgumentException("not a host name: " + host);
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("port out of range: " + port);
        }
    }

    /**
     * @param addressText the text the owner typed, e.g. {@code name.tun.ply.gg:49253}
     * @return the address, or empty when the text is not a host name with a port
     */
    public static Optional<HostAndPort> parse(final String addressText) {
        Objects.requireNonNull(addressText, "addressText");
        final Matcher addressMatcher = HOST_AND_PORT_PATTERN.matcher(addressText.trim());
        if (!addressMatcher.matches()) {
            return Optional.empty();
        }
        final String hostText = addressMatcher.group(1);
        final int portNumber = Integer.parseInt(addressMatcher.group(2));
        if (!HOST_NAME_PATTERN.matcher(hostText).matches() || portNumber < 1 || portNumber > 65535) {
            return Optional.empty();
        }
        return Optional.of(new HostAndPort(hostText, portNumber));
    }

    /**
     * @return the address in {@code host:port} form
     */
    @Override
    public String toString() {
        return host + ":" + port;
    }
}
