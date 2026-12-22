package io.github.lrobles917.servercraft.server;

/**
 * A one-line answer to "is the server up?", for the headless {@code status} command and
 * the window's status line.
 *
 * @param isConfigured true once a settings file exists ({@code server.json}, written by #4)
 * @param summary      plain-language status, e.g. "running, 2 players online" or "not configured"
 */
public record ServerStatus(boolean isConfigured, String summary) {
}
