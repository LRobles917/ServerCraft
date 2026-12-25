package io.github.lrobles917.servercraft.headless;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link HeadlessMain}: the same services as the window, without JavaFX — status
 * answers, up blocks on the same preflight, down saves the world, and a missing
 * runtime is a readable error instead of a stack trace.
 */
class HeadlessMainTest {

    @TempDir
    Path homeDirectory;

    private Path configDirectory;
    private Path dataDirectory;
    private final Map<String, CommandOutput> answersByCommand = new HashMap<>();

    private AppPathsService appPaths() {
        configDirectory = homeDirectory.resolve("config");
        dataDirectory = homeDirectory.resolve("data");
        return new AppPathsService(
                Map.ofEntries(
                        Map.entry("HOME", homeDirectory.toString()),
                        Map.entry("XDG_CONFIG_HOME", configDirectory.toString()),
                        Map.entry("XDG_DATA_HOME", dataDirectory.toString()),
                        Map.entry("XDG_CACHE_HOME", homeDirectory.resolve("cache").toString()),
                        Map.entry("XDG_STATE_HOME", homeDirectory.resolve("state").toString())),
                "Linux", homeDirectory);
    }

    private CommandRunner runner() {
        return (timeout, command) -> {
            final CommandOutput answer = answersByCommand.get(String.join(" ", command));
            if (answer == null) {
                return OperationResult.failure(new UserFacingError(
                        "missing", "'" + command.getFirst() + "' is not installed", "", "install it"));
            }
            return OperationResult.success(answer);
        };
    }

    private int runCapturing(final String commandName, final StringBuilder capturedOutput) {
        final ByteArrayOutputStream outputBytes = new ByteArrayOutputStream();
        final int exitCode = HeadlessMain.run(
                List.of(commandName), appPaths(),
                new PrintStream(outputBytes, true, StandardCharsets.UTF_8), runner());
        capturedOutput.append(outputBytes.toString(StandardCharsets.UTF_8));
        return exitCode;
    }

    @Test
    void statusWithoutSetupSaysSo() {
        final StringBuilder output = new StringBuilder();

        assertEquals(0, runCapturing("status", output));

        assertTrue(output.toString().startsWith("status: "));
        assertTrue(output.toString().contains("not configured"));
    }

    @Test
    void statusWithAStoppedContainerReportsStopped() throws IOException {
        appPaths();
        Files.createDirectories(configDirectory.resolve("servercraft"));
        Files.writeString(configDirectory.resolve("servercraft/server.json"), "{}");
        answersByCommand.put("podman --version", new CommandOutput(0, "podman version 6.2.1"));
        answersByCommand.put("podman inspect --format {{.State.Running}} servercraft",
                new CommandOutput(1, "no such container"));
        final StringBuilder output = new StringBuilder();

        assertEquals(0, runCapturing("status", output));

        assertTrue(output.toString().contains("status: stopped"));
    }

    @Test
    void downWithoutARuntimeIsAReadableError() {
        final StringBuilder output = new StringBuilder();

        assertEquals(1, runCapturing("down", output));

        assertTrue(output.toString().contains("Neither Podman nor Docker"));
    }

    @Test
    void aClosedDockerIsNotReportedAsAStoppedServer() throws IOException {
        appPaths();
        Files.createDirectories(configDirectory.resolve("servercraft"));
        Files.writeString(configDirectory.resolve("servercraft/server.json"), "{}");
        answersByCommand.put("docker --version", new CommandOutput(0, "Docker version 29.1.3"));
        answersByCommand.put("docker inspect --format {{.State.Running}} servercraft",
                new CommandOutput(1, "failed to connect to the docker API"));
        final StringBuilder statusOutput = new StringBuilder();
        final StringBuilder logsOutput = new StringBuilder();

        assertEquals(0, runCapturing("status", statusOutput));
        assertEquals(1, runCapturing("logs", logsOutput));

        assertTrue(statusOutput.toString().contains("Docker is installed, but it isn't answering"),
                statusOutput.toString());
        assertTrue(logsOutput.toString().contains("isn't running"), logsOutput.toString());
    }

    @Test
    void downSavesTheWorld() throws IOException {
        appPaths();
        Files.createDirectories(dataDirectory.resolve("servercraft"));
        Files.writeString(dataDirectory.resolve("servercraft/compose.yaml"), "name: servercraft\n");
        answersByCommand.put("podman --version", new CommandOutput(0, "podman version 6.2.1"));
        answersByCommand.put(
                "podman compose -f " + dataDirectory.resolve("servercraft/compose.yaml") + " stop",
                new CommandOutput(0, "stopped"));
        final StringBuilder output = new StringBuilder();

        assertEquals(0, runCapturing("down", output));

        assertTrue(output.toString().contains("stopped: the world was saved."));
    }

    @Test
    void upWhileTheServerRunsChangesNothing() {
        appPaths();
        assertTrue(new ProfileStoreService(appPaths())
                .saveActiveSettings(ServerSettings.defaultSettings()).isSuccess());
        answersByCommand.put("podman --version", new CommandOutput(0, "podman version 6.2.1"));
        answersByCommand.put("podman inspect --format {{.State.Running}} servercraft",
                new CommandOutput(0, "true"));
        final ByteArrayOutputStream outputBytes = new ByteArrayOutputStream();

        final int exitCode = HeadlessMain.run(List.of("up", "--memory", "10G"), appPaths(),
                new PrintStream(outputBytes, true, StandardCharsets.UTF_8), runner());

        final String output = outputBytes.toString(StandardCharsets.UTF_8);
        assertEquals(0, exitCode, output);
        assertTrue(output.contains("already running"), output);
        assertTrue(Files.notExists(dataDirectory.resolve("servercraft/compose.yaml")),
                "a running server's compose.yaml must not be rewritten");
    }

    @Test
    void profilesListsTheSavedServersWithTheActiveOneMarked() {
        final ProfileStoreService profileStore = new ProfileStoreService(appPaths());
        final StringBuilder emptyOutput = new StringBuilder();
        assertEquals(0, runCapturing("profiles", emptyOutput));
        assertTrue(emptyOutput.toString().contains("no saved servers yet"));
        assertTrue(profileStore.saveActiveSettings(ServerSettings.defaultSettings()).isSuccess());
        assertTrue(profileStore.createProfile("Second world", ServerSettings.defaultSettings(),
                new PackResolutionService(new ModClassificationService())
                        .resolvePack(Optional.empty()).getValue()).isSuccess());
        final StringBuilder output = new StringBuilder();

        assertEquals(0, runCapturing("profiles", output));

        assertEquals("  Second world\n* Vault Hunters Third Edition Remastered\n",
                output.toString().replace(System.lineSeparator(), "\n"));
    }

    @Test
    void upWithAnotherServerIsRefusedWhileOneRuns() {
        final ProfileStoreService profileStore = new ProfileStoreService(appPaths());
        assertTrue(profileStore.saveActiveSettings(ServerSettings.defaultSettings()).isSuccess());
        final String firstId = profileStore.readActiveProfileId().getValue();
        assertTrue(profileStore.createProfile("Second world", ServerSettings.defaultSettings(),
                new PackResolutionService(new ModClassificationService())
                        .resolvePack(Optional.empty()).getValue()).isSuccess());
        answersByCommand.put("podman --version", new CommandOutput(0, "podman version 6.2.1"));
        answersByCommand.put("podman inspect --format {{.State.Running}} servercraft",
                new CommandOutput(0, "true"));
        final ByteArrayOutputStream outputBytes = new ByteArrayOutputStream();

        final int exitCode = HeadlessMain.run(List.of("up", "--profile", "Second world"), appPaths(),
                new PrintStream(outputBytes, true, StandardCharsets.UTF_8), runner());

        final String output = outputBytes.toString(StandardCharsets.UTF_8);
        assertEquals(1, exitCode, output);
        assertTrue(output.contains("Only one server runs at a time"), output);
        assertEquals(firstId, profileStore.readActiveProfileId().getValue());
    }

    @Test
    void upWithoutSetupIsBlockedByPreflight() {
        final StringBuilder output = new StringBuilder();

        assertEquals(1, runCapturing("up", output));

        assertTrue(output.toString().contains("blocked:"));
        assertTrue(output.toString().contains("compose.yaml is missing"));
    }

    @Test
    void logsWithoutARuntimeIsAReadableError() {
        final StringBuilder output = new StringBuilder();

        assertEquals(1, runCapturing("logs", output));

        assertTrue(output.toString().contains("Neither Podman nor Docker"));
    }

    @Test
    void backupStillWaitsForSix() {
        final StringBuilder output = new StringBuilder();

        assertEquals(0, runCapturing("backup", output));

        assertTrue(output.toString().contains("arrives with #6"));
    }

    @Test
    void badUsageReturnsExitCodeTwoAndPrintsTheUsage() {
        final ByteArrayOutputStream outputBytes = new ByteArrayOutputStream();

        final int exitCode = HeadlessMain.run(
                List.of("restart"), appPaths(),
                new PrintStream(outputBytes, true, StandardCharsets.UTF_8), runner());

        assertEquals(2, exitCode);
        assertTrue(outputBytes.toString(StandardCharsets.UTF_8).contains("usage: servercraft --headless"));
    }
}
