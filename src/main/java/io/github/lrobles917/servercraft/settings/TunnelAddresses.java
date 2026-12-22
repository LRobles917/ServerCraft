package io.github.lrobles917.servercraft.settings;

import java.util.Objects;
import java.util.Optional;

/**
 * Where friends outside the owner's network reach the server, usually through playit.gg
 * tunnels (#8). Both are optional: without them only players on the owner's network can
 * join.
 *
 * @param gameAddress  what friends type in Minecraft, e.g. {@code name.tun.ply.gg}; a
 *                     host name, optionally with {@code :port}
 * @param voiceAddress the voice chat tunnel's public address with its port, e.g.
 *                     {@code name.tun.ply.gg:49253}; written into Simple Voice Chat's
 *                     {@code voice_host} at every Start
 */
public record TunnelAddresses(Optional<String> gameAddress, Optional<String> voiceAddress) {

    public TunnelAddresses {
        gameAddress = Objects.requireNonNull(gameAddress, "gameAddress")
                .map(String::trim)
                .filter(address -> !address.isEmpty());
        voiceAddress = Objects.requireNonNull(voiceAddress, "voiceAddress")
                .map(String::trim)
                .filter(address -> !address.isEmpty());
    }

    /**
     * @return no tunnel addresses: only players on the owner's network can join
     */
    public static TunnelAddresses none() {
        return new TunnelAddresses(Optional.empty(), Optional.empty());
    }
}
