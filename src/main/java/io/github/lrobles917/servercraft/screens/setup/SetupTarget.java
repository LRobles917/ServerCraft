package io.github.lrobles917.servercraft.screens.setup;

import java.util.Objects;

/**
 * Which server the setup form is about. It is fixed when the form opens, so a swap from
 * somewhere else meanwhile never saves one server's choices to another (#42).
 *
 * @param kind     the first server, one that exists, or a new one
 * @param serverId the folder name of the one that exists; blank for the others
 */
public record SetupTarget(Kind kind, String serverId) {

    /** What the form does. */
    public enum Kind {
        /** The very first setup: this PC and its first server in one go. */
        FIRST_SERVER,
        /** Changes a saved server, and this PC's own settings. */
        EXISTING_SERVER,
        /** Adds another server, with a new world. */
        NEW_SERVER
    }

    public SetupTarget {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(serverId, "serverId");
    }

    /**
     * @return the target for the very first setup
     */
    public static SetupTarget firstServer() {
        return new SetupTarget(Kind.FIRST_SERVER, "");
    }

    /**
     * @param serverId the server's folder name
     * @return the target for changing that server
     */
    public static SetupTarget existingServer(final String serverId) {
        return new SetupTarget(Kind.EXISTING_SERVER, serverId);
    }

    /**
     * @return the target for adding another server
     */
    public static SetupTarget newServer() {
        return new SetupTarget(Kind.NEW_SERVER, "");
    }
}
