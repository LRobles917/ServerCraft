package io.github.lrobles917.servercraft.headless;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Sleeper;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.download.CurseForgeFileService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.runtime.ContainerRuntimeService;
import io.github.lrobles917.servercraft.runtime.ProcessCommandRunner;
import io.github.lrobles917.servercraft.runtime.RuntimeDetection;
import io.github.lrobles917.servercraft.server.ConsoleReadinessService;
import io.github.lrobles917.servercraft.server.ContainerCommandService;
import io.github.lrobles917.servercraft.server.HostNameResolver;
import io.github.lrobles917.servercraft.server.PlayerListSyncService;
import io.github.lrobles917.servercraft.server.PreflightIssue;
import io.github.lrobles917.servercraft.server.PreflightReport;
import io.github.lrobles917.servercraft.server.PreflightService;
import io.github.lrobles917.servercraft.server.ServerLogTailer;
import io.github.lrobles917.servercraft.server.ServerStatusDetail;
import io.github.lrobles917.servercraft.server.ServerStatusService;
import io.github.lrobles917.servercraft.server.StartPreparationService;
import io.github.lrobles917.servercraft.server.VoiceChatAddressService;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.SettingsFileService;
import io.github.lrobles917.servercraft.update.AvailableUpdate;
import io.github.lrobles917.servercraft.update.InstallOutcome;
import io.github.lrobles917.servercraft.update.UpdateService;

/**
 * The headless entry point: drives the same Services as the window, without JavaFX, for
 * {@code servercraft --headless up|down|status|logs|backup}. {@code up} runs the same
 * preflight as the window (printing every warning), makes sure the server-files zip is
 * cached and verified, starts the container detached, then waits for the console and
 * brings the server's whitelist and operators in line with the settings, as the window
 * does (a sync that can't run is a warning, not a failed start); {@code down} is
 * {@code compose stop}, which saves the world; {@code status} answers through the same
 * status service; {@code logs} follows the container log until interrupted.
 * {@code backup} arrives with #6.
 */
public final class HeadlessMain {

    /**
     * Run without a window, against the real machine.
     *
     * @param arguments everything after the {@code --headless} flag
     * @param appPaths  the per-OS paths, normally {@code AppPathsService.forCurrentSystem()}
     * @param output    where answers are printed, normally {@code System.out}
     * @return the process exit code: 0 success, 1 the command failed, 2 bad usage
     */
    public static int run(
            final List<String> arguments,
            final AppPathsService appPaths,
            final PrintStream output) {
        return run(arguments, appPaths, output, new ProcessCommandRunner());
    }

    /**
     * Run with an injected command runner, for tests.
     *
     * @param arguments     everything after the {@code --headless} flag
     * @param appPaths      the per-OS paths
     * @param output        where answers are printed
     * @param commandRunner runs the container commands
     * @return the process exit code
     */
    static int run(
            final List<String> arguments,
            final AppPathsService appPaths,
            final PrintStream output,
            final CommandRunner commandRunner) {
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(appPaths, "appPaths");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(commandRunner, "commandRunner");
        final OperationResult<HeadlessInvocation> parseResult = new HeadlessCommandParser().parse(arguments);
        if (parseResult.isFailure()) {
            printError(output, parseResult.getError());
            return 2;
        }
        final HostPaths hostPaths = new HostPaths(appPaths.getDataDirectory(), appPaths.getCacheDirectory());
        final HeadlessInvocation invocation = parseResult.getValue();
        return switch (invocation.command()) {
            case STATUS -> runStatus(appPaths, hostPaths, commandRunner, output);
            case UP -> runUp(appPaths, hostPaths, commandRunner, invocation.memoryFlagGigabytes(), output);
            case DOWN -> runDown(hostPaths, commandRunner, output);
            case LOGS -> runLogs(hostPaths, commandRunner, output);
            case BACKUP -> {
                output.println("backup: not available yet - it arrives with #6.");
                yield 0;
            }
            case UPDATE -> runUpdate(
                    UpdateService.forCurrentSystem(appPaths, System.getenv(), commandRunner), output);
        };
    }

    /**
     * Updates ServerCraft itself, without opening it afterwards.
     *
     * @param updateService finds, downloads and installs the update
     * @param output        where answers are printed
     * @return the process exit code
     */
    static int runUpdate(final UpdateService updateService, final PrintStream output) {
        final OperationResult<Optional<AvailableUpdate>> checkResult = updateService.findUpdate();
        if (checkResult.isFailure()) {
            printError(output, checkResult.getError());
            return 1;
        }
        if (checkResult.getValue().isEmpty()) {
            output.println("update: this is the newest version.");
            return 0;
        }
        final AvailableUpdate update = checkResult.getValue().get();
        if (!update.isInstallable()) {
            output.println("update: ServerCraft " + update.version() + " is available. Download it from "
                    + update.releasePageUrl());
            return 0;
        }
        output.println("update: downloading ServerCraft " + update.version() + "...");
        final OperationResult<Path> downloadResult =
                updateService.downloadUpdate(update, ignoredProgress -> { }, () -> false);
        if (downloadResult.isFailure()) {
            printError(output, downloadResult.getError());
            return 1;
        }
        output.println("update: installing...");
        final OperationResult<InstallOutcome> installResult =
                updateService.installUpdate(update, downloadResult.getValue(), false);
        if (installResult.isFailure()) {
            printError(output, installResult.getError());
            return 1;
        }
        output.println(installResult.getValue() == InstallOutcome.INSTALLED
                ? "update: ServerCraft " + update.version() + " is installed."
                : "update: the installer runs as soon as ServerCraft has closed.");
        return 0;
    }

    private static int runStatus(
            final AppPathsService appPaths,
            final HostPaths hostPaths,
            final CommandRunner commandRunner,
            final PrintStream output) {
        // Even without a running engine the status can answer "not configured", so the
        // command service is made anyway; it reports unreachable rather than failing.
        final OperationResult<RuntimeDetection> detectionResult =
                new ContainerRuntimeService(commandRunner).detectRuntime();
        final ContainerCommandService containerCommands = new ContainerCommandService(
                commandRunner,
                detectionResult.isSuccess() ? detectionResult.getValue().composeCommand() : List.of(),
                hostPaths.serverDataDirectory().resolve("compose.yaml"));
        final OperationResult<ServerStatusDetail> statusResult =
                new ServerStatusService(appPaths, containerCommands).getServerStatus();
        if (statusResult.isFailure()) {
            printError(output, statusResult.getError());
            return 1;
        }
        final ServerStatusDetail status = statusResult.getValue();
        output.println("status: " + status.summary());
        if (!status.playersLine().isBlank()) {
            output.println("players: " + status.playersLine());
        }
        if (!status.memoryUsage().isBlank()) {
            output.println("memory: " + status.memoryUsage());
        }
        return 0;
    }

    private static int runUp(
            final AppPathsService appPaths,
            final HostPaths hostPaths,
            final CommandRunner commandRunner,
            final OptionalInt memoryFlagGigabytes,
            final PrintStream output) {
        final OperationResult<ServerSettings> settingsResult = new SettingsFileService()
                .readSettings(appPaths.getConfigDirectory().resolve("server.json"));
        if (settingsResult.isFailure()) {
            printError(output, settingsResult.getError());
            return 1;
        }
        final ServerSettings settings = settingsResult.getValue();
        final OperationResult<ContainerCommandService> runningCheckCommands =
                containerCommands(hostPaths, commandRunner);
        if (runningCheckCommands.isSuccess()) {
            final OperationResult<Boolean> runningResult = runningCheckCommands.getValue().isContainerRunning();
            if (runningResult.isSuccess() && runningResult.getValue()) {
                output.println("up: the server is already running. A new amount of RAM applies"
                        + " after down, then up.");
                return 0;
            }
        }
        final PackResolutionService packResolutionService =
                PackResolutionService.createForConfigDirectory(appPaths.getConfigDirectory());
        final OperationResult<PreflightReport> preflightResult = new PreflightService(
                new ContainerRuntimeService(commandRunner),
                new EnvFileService(),
                MemoryAllocationService.createForThisComputer(commandRunner),
                packResolutionService)
                .runPreflight(settings, hostPaths, memoryFlagGigabytes);
        if (preflightResult.isFailure()) {
            printError(output, preflightResult.getError());
            return 1;
        }
        final PreflightReport preflightReport = preflightResult.getValue();
        for (final PreflightIssue warningIssue : preflightReport.getWarnings()) {
            output.println("warning: " + warningIssue.message());
        }
        if (!preflightReport.isStartable()) {
            for (final PreflightIssue blockingIssue : preflightReport.getBlockingIssues()) {
                output.println("blocked: " + blockingIssue.message());
                if (!blockingIssue.hint().isBlank()) {
                    output.println("  " + blockingIssue.hint());
                }
            }
            return 1;
        }
        final OperationResult<ContainerCommandService> commandsResult =
                containerCommands(hostPaths, commandRunner);
        if (commandsResult.isFailure()) {
            printError(output, commandsResult.getError());
            return 1;
        }
        final OperationResult<MemoryAllocation> memoryResult = new StartPreparationService(
                hostPaths,
                new ComposeWriterService(isLinux()),
                MemoryAllocationService.createForThisComputer(commandRunner),
                packResolutionService,
                System.getenv())
                .prepareComposeFile(settings, memoryFlagGigabytes);
        if (memoryResult.isFailure()) {
            printError(output, memoryResult.getError());
            return 1;
        }
        output.println("memory: " + memoryResult.getValue().gigabytes() + " GB ("
                + memoryResult.getValue().reason() + ")");
        // A voice address that can't be set is a warning, never a reason not to start.
        final OperationResult<String> voiceResult = new VoiceChatAddressService(
                hostPaths,
                HostNameResolver.createSystemResolver(),
                commandRunner,
                commandsResult.getValue().getRuntimeBinary())
                .applyVoiceTunnelAddress(settings.tunnelAddresses().voiceAddress());
        if (voiceResult.isFailure()) {
            printWarning(output, voiceResult.getError());
        } else if (!voiceResult.getValue().isBlank()) {
            output.println("voice chat: " + voiceResult.getValue());
        }
        output.println("ensuring the pack's server-files zip is cached and verified...");
        final OperationResult<String> keyResult = new EnvFileService()
                .readCurseForgeApiKey(hostPaths.serverDataDirectory().resolve(".env"));
        final OperationResult<?> zipResult = keyResult.isFailure()
                ? OperationResult.failure(keyResult.getError())
                : keyResult.flatMap(storedKey -> new CurseForgeFileService(storedKey)
                        .ensureServerFilesZip(
                                packResolutionService
                                        .resolvePack(settings.instanceDirectory())
                                        .getValue().profile(),
                                hostPaths.serverCacheDirectory()));
        if (zipResult.isFailure()) {
            printError(output, zipResult.getError());
            return 1;
        }
        final OperationResult<Void> startResult = commandsResult.getValue().startServer();
        if (startResult.isFailure()) {
            printError(output, startResult.getError());
            return 1;
        }
        output.println("started: the server is coming up; the world saves on stop.");
        settings.tunnelAddresses().gameAddress()
                .ifPresent(gameAddress -> output.println("friends join at: " + gameAddress));
        syncPlayerListsWhenReady(settings, hostPaths, commandsResult.getValue(), output);
        return 0;
    }

    /**
     * Waits for the console, then makes the server's whitelist and operators match the
     * settings. The server already runs at this point, so anything that goes wrong is
     * printed as a warning and the start still counts as a success.
     */
    private static void syncPlayerListsWhenReady(
            final ServerSettings settings,
            final HostPaths hostPaths,
            final ContainerCommandService containerCommands,
            final PrintStream output) {
        output.println("waiting for the server's console to sync the whitelist and operators (up to "
                + ConsoleReadinessService.DEFAULT_WAIT_LIMIT.toMinutes() + " minutes)...");
        final OperationResult<Duration> readyResult = new ConsoleReadinessService(
                containerCommands::isContainerRunning,
                containerCommands::sendConsoleCommand,
                Sleeper.createThreadSleeper(),
                ConsoleReadinessService.DEFAULT_POLL_INTERVAL,
                ConsoleReadinessService.DEFAULT_WAIT_LIMIT)
                .waitForConsole();
        if (readyResult.isFailure()) {
            printWarning(output, readyResult.getError());
            return;
        }
        output.println("console answered after about " + readyResult.getValue().toSeconds() + " s.");
        final OperationResult<List<String>> syncResult = new PlayerListSyncService(
                hostPaths.getServerWorldDirectory(), containerCommands::sendConsoleCommand)
                .syncPlayerLists(settings.whitelistedPlayers(), settings.operators());
        if (syncResult.isFailure()) {
            printWarning(output, syncResult.getError());
            return;
        }
        if (syncResult.getValue().isEmpty()) {
            output.println("whitelist and operators already match the settings.");
            return;
        }
        syncResult.getValue().forEach(commandReport -> output.println("synced: " + commandReport));
    }

    private static int runDown(
            final HostPaths hostPaths, final CommandRunner commandRunner, final PrintStream output) {
        final OperationResult<ContainerCommandService> commandsResult =
                containerCommands(hostPaths, commandRunner);
        if (commandsResult.isFailure()) {
            printError(output, commandsResult.getError());
            return 1;
        }
        final OperationResult<Void> stopResult = commandsResult.getValue().stopServer();
        if (stopResult.isFailure()) {
            printError(output, stopResult.getError());
            return 1;
        }
        output.println("stopped: the world was saved.");
        return 0;
    }

    private static int runLogs(
            final HostPaths hostPaths, final CommandRunner commandRunner, final PrintStream output) {
        final OperationResult<ContainerCommandService> commandsResult =
                containerCommands(hostPaths, commandRunner);
        if (commandsResult.isFailure()) {
            printError(output, commandsResult.getError());
            return 1;
        }
        final OperationResult<ServerLogTailer> tailerResult =
                commandsResult.getValue().followServerLog(output::println);
        if (tailerResult.isFailure()) {
            printError(output, tailerResult.getError());
            return 1;
        }
        output.println("following the server log (stop with Ctrl+C)");
        try {
            // Blocks until the process is interrupted; the tail prints meanwhile.
            Thread.currentThread().join();
        } catch (final InterruptedException stoppedFollowing) {
            Thread.currentThread().interrupt();
        } finally {
            tailerResult.getValue().close();
        }
        return 0;
    }

    private static OperationResult<ContainerCommandService> containerCommands(
            final HostPaths hostPaths, final CommandRunner commandRunner) {
        final OperationResult<RuntimeDetection> detectionResult =
                new ContainerRuntimeService(commandRunner).detectRuntime();
        if (detectionResult.isFailure()) {
            return OperationResult.failure(detectionResult.getError());
        }
        final RuntimeDetection detection = detectionResult.getValue();
        if (!detection.isAvailable()) {
            return OperationResult.failure(new UserFacingError(
                    "No container runtime",
                    "Neither Podman nor Docker was found on this machine.",
                    "",
                    detection.problemHint()));
        }
        if (!detection.isEngineRunning()) {
            return OperationResult.failure(new UserFacingError(
                    "The container engine isn't running",
                    detection.problemMessage(),
                    "",
                    detection.problemHint()));
        }
        return OperationResult.success(new ContainerCommandService(
                commandRunner,
                detection.composeCommand(),
                hostPaths.serverDataDirectory().resolve("compose.yaml")));
    }

    private static void printWarning(final PrintStream output, final UserFacingError warning) {
        output.println("warning: " + warning.getErrorTitle() + ": " + warning.getErrorMessage()
                + (warning.getSuggestedAction().isEmpty() ? "" : " " + warning.getSuggestedAction()));
    }

    private static void printError(final PrintStream output, final UserFacingError error) {
        output.println("servercraft: " + error.getErrorMessage()
                + (error.getSuggestedAction().isEmpty() ? "" : " " + error.getSuggestedAction()));
    }

    private HeadlessMain() {
        throw new AssertionError("not instantiable");
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }
}
