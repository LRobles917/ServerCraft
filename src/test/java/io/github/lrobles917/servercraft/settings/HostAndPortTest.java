package io.github.lrobles917.servercraft.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

/**
 * {@link HostAndPort}: the voice chat tunnel's address is a host name or IPv4 address
 * with a port; anything else is refused.
 */
class HostAndPortTest {

    @Test
    void aTunnelNameWithAPortIsAccepted() {
        assertEquals(Optional.of(new HostAndPort("edu-imported.tun.ply.gg", 49253)),
                HostAndPort.parse(" edu-imported.tun.ply.gg:49253 "));
        assertEquals(Optional.of(new HostAndPort("147.185.221.218", 49253)),
                HostAndPort.parse("147.185.221.218:49253"));
        assertEquals("edu-imported.tun.ply.gg:49253",
                HostAndPort.parse("edu-imported.tun.ply.gg:49253").orElseThrow().toString());
    }

    @Test
    void addressesWithoutAPortOrWithJunkAreRefused() {
        for (final String notAnAddress : new String[] {
                "edu-imported.tun.ply.gg", "edu-imported.tun.ply.gg:", "edu-imported.tun.ply.gg:0",
                "edu-imported.tun.ply.gg:70000", "https://edu-imported.tun.ply.gg:49253",
                "name with spaces:49253", ":49253", "-bad-.example:49253"}) {
            assertTrue(HostAndPort.parse(notAnAddress).isEmpty(), notAnAddress);
        }
    }
}
