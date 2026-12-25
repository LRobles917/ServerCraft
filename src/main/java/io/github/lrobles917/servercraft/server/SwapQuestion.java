package io.github.lrobles917.servercraft.server;

import java.util.Objects;

/**
 * What to ask before another server becomes the active one (#42).
 *
 * @param wantedId    the server to switch to
 * @param wantedName  its name
 * @param currentName the active server's name
 * @param isRunning   true when the active server runs, so switching stops it
 * @param playersLine who is online, as the server says it; blank when it doesn't answer
 */
public record SwapQuestion(
        String wantedId, String wantedName, String currentName, boolean isRunning, String playersLine) {

    public SwapQuestion {
        Objects.requireNonNull(wantedId, "wantedId");
        Objects.requireNonNull(wantedName, "wantedName");
        Objects.requireNonNull(currentName, "currentName");
        Objects.requireNonNull(playersLine, "playersLine");
    }
}
