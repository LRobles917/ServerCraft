package io.github.lrobles917.servercraft.server;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.paths.AppPathsService;

/**
 * Reports whether the server has been set up. Scaffold placeholder from #2: it only
 * checks for the settings file; the real container status (running, players, memory)
 * arrives with #5 and replaces the summary this produces.
 */
public final class ServerStatusService implements Service {

    /**
     * The settings file #4's settings screen will write; its absence means "not set up".
     */
    static final String SETTINGS_FILE_NAME = "server.json";

    private final Path settingsFile;

    /**
     * @param appPaths the per-OS paths; the settings file is expected in the config directory
     */
    public ServerStatusService(final AppPathsService appPaths) {
        Objects.requireNonNull(appPaths, "appPaths");
        this.settingsFile = appPaths.getConfigDirectory().resolve(SETTINGS_FILE_NAME);
    }

    /**
     * @return the server's status, never an exception
     */
    public OperationResult<ServerStatus> getServerStatus() {
        try {
            final boolean isConfigured = Files.isRegularFile(settingsFile);
            final String summary = isConfigured
                    ? "configured, but the container is not managed yet (that arrives with #5)"
                    : "not configured: run the launcher window once setup lands (#4, #5)";
            return OperationResult.success(new ServerStatus(isConfigured, summary));
        } catch (final SecurityException checkException) {
            return OperationResult.failure(new UserFacingError(
                    "Cannot read the settings folder",
                    "ServerCraft could not look for its settings file.",
                    checkException.toString(),
                    "Check the permissions of your config folder, then try again."));
        }
    }
}
