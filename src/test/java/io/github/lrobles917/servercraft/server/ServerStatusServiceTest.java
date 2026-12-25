package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ServerStatusService}: the container's own console is the witness — running,
 * starting, stopped, or an unreachable runtime — against a fake command runner.
 */
class ServerStatusServiceTest {

    @TempDir
    Path homeDirectory;

    private Path configDirectory;
    private final Map<String, CommandOutput> answersByCommand = new HashMap<>();

    @BeforeEach
    void setUp() {
        configDirectory = homeDirectory.resolve("config");
    }

    private CommandRunner runner() {
        return (timeout, command) -> {
            final CommandOutput answer = answersByCommand.get(String.join(" ", command));
            if (answer == null) {
                return OperationResult.failure(new UserFacingError(
                        "no runtime", "podman is missing", "", "install it"));
            }
            return OperationResult.success(answer);
        };
    }

    private ServerStatusService statusService() {
        final AppPathsService appPaths = new AppPathsService(
                Map.ofEntries(
                        Map.entry("HOME", homeDirectory.toString()),
                        Map.entry("XDG_CONFIG_HOME", configDirectory.toString())),
                "Linux", homeDirectory);
        return new ServerStatusService(new ProfileStoreService(appPaths), new ContainerCommandService(
                runner(), List.of("podman", "compose"), homeDirectory.resolve("compose.yaml")));
    }

    @Test
    void withoutSettingsFileTheServerIsNotConfigured() {
        final OperationResult<ServerStatusDetail> statusResult = statusService().getServerStatus();

        assertTrue(statusResult.isSuccess());
        assertEquals(false, statusResult.getValue().isConfigured());
        assertEquals(ServerRuntimeState.STOPPED, statusResult.getValue().state());
        assertTrue(statusResult.getValue().summary().contains("not configured"));
    }

    @Test
    void withSettingsAndNoContainerTheServerIsStopped() throws Exception {
        Files.createDirectories(configDirectory.resolve("servercraft"));
        Files.writeString(configDirectory.resolve("servercraft/server.json"), "{}");
        answersByCommand.put("podman inspect --format {{.State.Running}} servercraft",
                new CommandOutput(1, "no such container"));

        final OperationResult<ServerStatusDetail> statusResult = statusService().getServerStatus();

        assertTrue(statusResult.isSuccess());
        assertEquals(ServerRuntimeState.STOPPED, statusResult.getValue().state());
        assertEquals("stopped", statusResult.getValue().summary());
    }

    @Test
    void aRunningContainerThatCannotAnswerConsoleIsStarting() throws Exception {
        Files.createDirectories(configDirectory.resolve("servercraft"));
        Files.writeString(configDirectory.resolve("servercraft/server.json"), "{}");
        answersByCommand.put("podman inspect --format {{.State.Running}} servercraft",
                new CommandOutput(0, "true\n"));
        answersByCommand.put("podman exec servercraft rcon-cli list",
                new CommandOutput(1, "connection refused"));

        final OperationResult<ServerStatusDetail> statusResult = statusService().getServerStatus();

        assertEquals(ServerRuntimeState.STARTING, statusResult.getValue().state());
        assertEquals("starting up", statusResult.getValue().summary());
    }

    @Test
    void anAnsweringConsoleMeansRunningWithPlayersAndMemory() throws Exception {
        Files.createDirectories(configDirectory.resolve("servercraft"));
        Files.writeString(configDirectory.resolve("servercraft/server.json"), "{}");
        answersByCommand.put("podman inspect --format {{.State.Running}} servercraft",
                new CommandOutput(0, "true\n"));
        answersByCommand.put("podman exec servercraft rcon-cli list",
                new CommandOutput(0, "There are 2 of a max of 20 players online\n"));
        answersByCommand.put("podman stats --no-stream --format {{.MemUsage}} servercraft",
                new CommandOutput(0, "7.14GB / 14gB\n"));

        final OperationResult<ServerStatusDetail> statusResult = statusService().getServerStatus();

        assertEquals(ServerRuntimeState.RUNNING, statusResult.getValue().state());
        assertEquals("There are 2 of a max of 20 players online", statusResult.getValue().playersLine());
        assertEquals("7.14GB / 14gB", statusResult.getValue().memoryUsage());
        assertEquals("running", statusResult.getValue().summary());
    }

    @Test
    void anUnreachableRuntimeIsUnavailable() throws Exception {
        Files.createDirectories(configDirectory.resolve("servercraft"));
        Files.writeString(configDirectory.resolve("servercraft/server.json"), "{}");

        final OperationResult<ServerStatusDetail> statusResult = statusService().getServerStatus();

        assertEquals(ServerRuntimeState.UNAVAILABLE, statusResult.getValue().state());
        assertTrue(statusResult.getValue().summary().contains("could not be reached"));
    }
}
