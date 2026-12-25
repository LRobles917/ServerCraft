package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.pack.BuiltInPackSource;
import io.github.lrobles917.servercraft.pack.ServerFiles;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.runtime.ContainerRuntimeService;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link PreflightService}: every missing piece becomes a plain message with what to
 * do about it; memory that may not fit warns instead of blocking (#10).
 */
class PreflightServiceTest {

    private static final String PLENTY_OF_MEMORY = "MemAvailable: 20000000 kB";
    private static final String TIGHT_MEMORY = "MemAvailable: 8000000 kB";

    private static CommandRunner runnerWithPodman() {
        return (timeout, command) -> OperationResult.success(
                new CommandOutput(0, "podman version 6.2.1"));
    }

    private static CommandRunner runnerWithNothing() {
        return (timeout, command) -> OperationResult.failure(new UserFacingError(
                "missing", "'" + command.getFirst() + "' is not installed", "", "install it"));
    }

    private static PreflightService preflight(final CommandRunner runner, final String meminfoText) {
        return new PreflightService(
                new ContainerRuntimeService(runner, "Linux"),
                new EnvFileService(),
                new MemoryAllocationService(() -> meminfoText, OptionalLong::empty));
    }

    private static HostPaths hostPaths(final Path dataDirectory, final Path cacheDirectory) {
        return new HostPaths(dataDirectory, cacheDirectory, dataDirectory.resolve("data"));
    }

    private static ServerSettings settingsWithPorts(final int gamePort, final int voicePort) {
        return new ServerSettings(
                Optional.empty(), Optional.empty(),
                io.github.lrobles917.servercraft.settings.WorldType.SKY_VAULTS,
                gamePort, voicePort, "test motd", List.of(), List.of(), Optional.of("normal"), Optional.of(10));
    }

    private static void writeApiKey(final Path dataDirectory) throws IOException {
        Files.createDirectories(dataDirectory);
        Files.writeString(dataDirectory.resolve(".env"),
                "# secrets\nCF_API_KEY='test-key'\nRCON_PASSWORD='pw'\n");
    }

    private static void writeComposeFile(final Path dataDirectory) throws IOException {
        Files.createDirectories(dataDirectory);
        Files.writeString(dataDirectory.resolve("compose.yaml"), "name: servercraft\n");
    }

    @Test
    void aMissingRuntimeBlocksStartWithTheInstallHint(@TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) throws IOException {
        writeApiKey(dataDirectory);
        writeComposeFile(dataDirectory);

        final OperationResult<PreflightReport> reportResult = preflight(
                runnerWithNothing(), PLENTY_OF_MEMORY)
                .runPreflight(settingsWithPorts(45565, 45454), BuiltInPackSource.getPackDefinition(),
                        hostPaths(dataDirectory, cacheDirectory));

        assertTrue(reportResult.isSuccess());
        final PreflightReport report = reportResult.getValue();
        assertTrue(!report.isStartable());
        assertEquals(1, report.getBlockingIssues().size());
        assertTrue(report.getBlockingIssues().getFirst().message().contains("No container runtime"));
        assertTrue(report.getBlockingIssues().getFirst().hint().contains("dnf install podman"));
    }

    @Test
    void aClosedDockerBlocksStartAndSaysToOpenIt(@TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) throws IOException {
        writeApiKey(dataDirectory);
        writeComposeFile(dataDirectory);
        final CommandRunner dockerClosedRunner = (timeout, command) ->
                command.equals(List.of("docker", "--version"))
                        ? OperationResult.success(new CommandOutput(0, "Docker version 29.1.3"))
                        : OperationResult.success(new CommandOutput(1, "failed to connect to the docker API"));

        final PreflightReport report = preflight(dockerClosedRunner, PLENTY_OF_MEMORY)
                .runPreflight(settingsWithPorts(45565, 45454), BuiltInPackSource.getPackDefinition(),
                        hostPaths(dataDirectory, cacheDirectory))
                .getValue();

        assertTrue(!report.isStartable());
        assertEquals("Docker isn't running.", report.getBlockingIssues().getFirst().message());
        assertTrue(report.getBlockingIssues().getFirst().hint().contains("Start it"));
    }

    @Test
    void aMissingKeyOrComposeFileBlocksStart(@TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) throws IOException {
        writeComposeFile(dataDirectory);

        final OperationResult<PreflightReport> reportResult = preflight(
                runnerWithPodman(), PLENTY_OF_MEMORY)
                .runPreflight(settingsWithPorts(45565, 45454), BuiltInPackSource.getPackDefinition(),
                        hostPaths(dataDirectory, cacheDirectory));

        assertTrue(!reportResult.getValue().isStartable());
        assertTrue(reportResult.getValue().getBlockingIssues().stream()
                .anyMatch(issue -> issue.message().contains("API key is not set")));
    }

    @Test
    void anUncachedZipWarnsButDoesNotBlock(@TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) throws IOException {
        writeApiKey(dataDirectory);
        writeComposeFile(dataDirectory);

        final OperationResult<PreflightReport> reportResult = preflight(
                runnerWithPodman(), PLENTY_OF_MEMORY)
                .runPreflight(settingsWithPorts(45565, 45454), BuiltInPackSource.getPackDefinition(),
                        hostPaths(dataDirectory, cacheDirectory));

        assertTrue(reportResult.getValue().isStartable());
        assertTrue(reportResult.getValue().getWarnings().stream()
                .anyMatch(issue -> issue.message().contains("server-files zip is not cached")));
        assertTrue(reportResult.getValue().getWarnings().stream()
                .anyMatch(issue -> issue.hint().contains("(about 297 MB)")));
    }

    @Test
    void aMissingZipThatWasBuiltHereBlocksStart(@TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) throws IOException {
        writeApiKey(dataDirectory);
        writeComposeFile(dataDirectory);

        final OperationResult<PreflightReport> reportResult = preflight(
                runnerWithPodman(), PLENTY_OF_MEMORY)
                .runPreflight(settingsWithPorts(45565, 45454), BuiltInPackSource.getPackDefinition()
                                .withServerFiles(ServerFiles.createBuilt("abc", 3)),
                        hostPaths(dataDirectory, cacheDirectory));

        assertTrue(!reportResult.getValue().isStartable());
        assertTrue(reportResult.getValue().getBlockingIssues().stream()
                .anyMatch(issue -> issue.hint().contains("Rebuild from your instance")));
    }

    @Test
    void aCachedZipRaisesNoWarning(@TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) throws IOException {
        writeApiKey(dataDirectory);
        writeComposeFile(dataDirectory);
        final Path zipFile = cacheDirectory.resolve("downloads/10203038/server-files.zip");
        Files.createDirectories(zipFile.getParent());
        Files.write(zipFile, new byte[] {1, 2, 3});

        final OperationResult<PreflightReport> reportResult = preflight(
                runnerWithPodman(), PLENTY_OF_MEMORY)
                .runPreflight(settingsWithPorts(45565, 45454), BuiltInPackSource.getPackDefinition(),
                        hostPaths(dataDirectory, cacheDirectory));

        assertTrue(reportResult.getValue().isStartable());
        assertTrue(reportResult.getValue().getWarnings().isEmpty());
    }

    @Test
    void memoryThatMayNotFitWarnsInsteadOfBlocking(@TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) throws IOException {
        writeApiKey(dataDirectory);
        writeComposeFile(dataDirectory);
        final Path zipFile = cacheDirectory.resolve("downloads/10203038/server-files.zip");
        Files.createDirectories(zipFile.getParent());
        Files.write(zipFile, new byte[] {1, 2, 3});
        final ServerSettings largeMemory = new ServerSettings(
                Optional.empty(), Optional.of(12),
                io.github.lrobles917.servercraft.settings.WorldType.SKY_VAULTS,
                45565, 45454, "test motd", List.of(), List.of(), Optional.of("normal"), Optional.of(10));

        final OperationResult<PreflightReport> reportResult = preflight(
                runnerWithPodman(), TIGHT_MEMORY)
                .runPreflight(largeMemory, BuiltInPackSource.getPackDefinition(),
                        hostPaths(dataDirectory, cacheDirectory));

        assertTrue(reportResult.getValue().isStartable());
        assertTrue(reportResult.getValue().getWarnings().stream()
                .anyMatch(issue -> issue.message().contains("may not fit")));
    }

    @Test
    void aBusyPortBlocksStart(@TempDir final Path dataDirectory, @TempDir final Path cacheDirectory)
            throws IOException {
        writeApiKey(dataDirectory);
        writeComposeFile(dataDirectory);
        final Path zipFile = cacheDirectory.resolve("downloads/10203038/server-files.zip");
        Files.createDirectories(zipFile.getParent());
        Files.write(zipFile, new byte[] {1, 2, 3});
        try (ServerSocket busyPort = new ServerSocket(0)) {
            final ServerSettings busyPortSettings =
                    settingsWithPorts(busyPort.getLocalPort(), 45454);

            final OperationResult<PreflightReport> reportResult = preflight(
                    runnerWithPodman(), PLENTY_OF_MEMORY)
                    .runPreflight(busyPortSettings, BuiltInPackSource.getPackDefinition(),
                        hostPaths(dataDirectory, cacheDirectory));

            assertTrue(!reportResult.getValue().isStartable());
            assertTrue(reportResult.getValue().getBlockingIssues().stream()
                    .anyMatch(issue -> issue.message().contains("is already in use")));
        }
    }
}
