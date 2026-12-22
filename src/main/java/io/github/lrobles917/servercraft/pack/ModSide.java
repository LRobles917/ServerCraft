package io.github.lrobles917.servercraft.pack;

import java.util.Optional;

/**
 * Which side of the connection a mod must be on. "Shaderpack" is its own side: a
 * shaderpack never goes on a server, and it never blocks a login either.
 */
public enum ModSide {

    BOTH,
    CLIENT,
    SERVER,
    SHADERPACK;

    /**
     * @param name the word used in mod-sides.json: "both", "client", "server" or "shaderpack"
     * @return the side, or empty if the word names no side
     */
    public static Optional<ModSide> parse(final String name) {
        return switch (name) {
            case "both" -> Optional.of(BOTH);
            case "client" -> Optional.of(CLIENT);
            case "server" -> Optional.of(SERVER);
            case "shaderpack" -> Optional.of(SHADERPACK);
            default -> Optional.empty();
        };
    }
}
