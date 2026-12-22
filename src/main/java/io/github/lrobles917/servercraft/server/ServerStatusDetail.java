package io.github.lrobles917.servercraft.server;

/**
 * One status answer for the window and the headless {@code status} command.
 *
 * @param isConfigured true once server.json exists — setup has been saved
 * @param state        stopped, starting, running, or unreachable runtime
 * @param playersLine  the console's own answer to {@code list}, when the server runs
 * @param memoryUsage  the container's memory line, when it can be read; may be empty
 * @param summary      plain-language status, one line
 */
public record ServerStatusDetail(
        boolean isConfigured,
        ServerRuntimeState state,
        String playersLine,
        String memoryUsage,
        String summary) {
}
