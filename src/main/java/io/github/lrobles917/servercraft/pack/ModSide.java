package io.github.lrobles917.servercraft.pack;

import java.util.Arrays;
import java.util.Optional;

/**
 * Which side of the connection a mod must be on. "Shaderpack" is its own side: a
 * shaderpack never goes on a server, and it never blocks a login either.
 */
public enum ModSide {

    BOTH("both"),
    CLIENT("client"),
    SERVER("server"),
    SHADERPACK("shaderpack");

    private final String fileWord;

    ModSide(final String fileWord) {
        this.fileWord = fileWord;
    }

    /**
     * @return the word mod-sides.json uses for this side, which {@link #parse} reads back
     */
    public String getFileWord() {
        return fileWord;
    }

    /**
     * @return true when the server needs a mod on this side
     */
    public boolean isOnServer() {
        return this == BOTH || this == SERVER;
    }

    /**
     * @param name the word used in mod-sides.json: "both", "client", "server" or "shaderpack"
     * @return the side, or empty if the word names no side
     */
    public static Optional<ModSide> parse(final String name) {
        return Arrays.stream(values())
                .filter(side -> side.fileWord.equals(name))
                .findFirst();
    }
}
