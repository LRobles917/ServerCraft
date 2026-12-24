package io.github.lrobles917.servercraft.server;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.paths.AppPathsService;

/**
 * One status answer: is the server set up, and is it stopped, starting or running? The
 * container's own console is the witness — {@code rcon-cli list} answering means the
 * game server is up and joinable — with the container's memory usage alongside.
 */
public final class ServerStatusService implements Service {

    static final String SETTINGS_FILE_NAME = "server.json";

    private final Path settingsFile;
    private final ContainerCommandService containerCommands;

    /**
     * @param appPaths          the per-OS paths, whose config directory holds server.json
     * @param containerCommands the container calls, through the detected runtime
     */
    public ServerStatusService(
            final AppPathsService appPaths, final ContainerCommandService containerCommands) {
        Objects.requireNonNull(appPaths, "appPaths");
        this.settingsFile = appPaths.getConfigDirectory().resolve(SETTINGS_FILE_NAME);
        this.containerCommands = Objects.requireNonNull(containerCommands, "containerCommands");
    }

    /**
     * @return the server's status, never an exception
     */
    public OperationResult<ServerStatusDetail> getServerStatus() {
        final boolean isConfigured;
        try {
            isConfigured = Files.isRegularFile(settingsFile);
        } catch (final SecurityException checkException) {
            return OperationResult.failure(new io.github.lrobles917.servercraft.core.UserFacingError(
                    "The settings folder could not be read",
                    "ServerCraft could not look for its settings file.",
                    checkException.toString(),
                    "Check the permissions of the config folder, then try again."));
        }
        if (!isConfigured) {
            return OperationResult.success(new ServerStatusDetail(
                    false, ServerRuntimeState.STOPPED, "", "",
                    "not configured: run setup first"));
        }
        final OperationResult<Boolean> runningResult = containerCommands.isContainerRunning();
        if (runningResult.isFailure()) {
            return OperationResult.success(new ServerStatusDetail(
                    true, ServerRuntimeState.UNAVAILABLE, "", "",
                    "the container runtime could not be reached: "
                            + runningResult.getError().getErrorMessage() + " "
                            + runningResult.getError().getSuggestedAction()));
        }
        if (!runningResult.getValue()) {
            return OperationResult.success(new ServerStatusDetail(
                    true, ServerRuntimeState.STOPPED, "", "", "stopped"));
        }
        final OperationResult<String> playersResult = containerCommands.sendConsoleCommand("list");
        if (playersResult.isFailure()) {
            return OperationResult.success(new ServerStatusDetail(
                    true, ServerRuntimeState.STARTING, "", "", "starting up"));
        }
        final OperationResult<String> memoryResult = containerCommands.readMemoryUsage();
        final String memoryUsage = memoryResult.isSuccess() ? memoryResult.getValue().trim() : "";
        return OperationResult.success(new ServerStatusDetail(
                true, ServerRuntimeState.RUNNING, playersResult.getValue().trim(), memoryUsage,
                "running"));
    }
}
