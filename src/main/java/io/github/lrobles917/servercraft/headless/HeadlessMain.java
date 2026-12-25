package io.github.lrobles917.servercraft.headless;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Sleeper;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.download.CurseForgeFileService;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileEntry;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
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
import io.github.lrobles917.servercraft.server.ProfileSwitchService;
import io.github.lrobles917.servercraft.server.ServerFilesUnpackOutcome;
import io.github.lrobles917.servercraft.server.ServerFilesUnpackService;
import io.github.lrobles917.servercraft.server.ServerLogTailer;
import io.github.lrobles917.servercraft.server.ServerStatusDetail;
import io.github.lrobles917.servercraft.server.ServerStatusService;
import io.github.lrobles917.servercraft.server.StartPreparationService;
import io.github.lrobles917.servercraft.server.VoiceChatAddressService;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;

/**
 * The headless entry point: drives the same Services as the window, without JavaFX, for
 * {@code servercraft --headless up|down|status|logs|backup|profiles}. All of them act on
 * the active server (#39); {@code up --profile <name>} makes another one active first, and
 * {@code profiles} lists them. {@code up} runs the same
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
        final ProfileStoreService profileStore = new ProfileStoreService(appPaths);
        final Path composeFile = appPaths.getDataDirectory().resolve("compose.yaml");
        final HeadlessInvocation invocation = parseResult.getValue();
        return switch (invocation.command()) {
            case STATUS -> runStatus(profileStore, composeFile, commandRunner, output);
            case UP -> runUp(appPaths, profileStore, composeFile, commandRunner, invocation, output);
            case DOWN -> runDown(composeFile, commandRunner, output);
            case LOGS -> runLogs(composeFile, commandRunner, output);
            case BACKUP -> {
                output.println("backup: not available yet - it arrives with #6.");
                yield 0;
            }
            case PROFILES -> runProfiles(profileStore, output);
        };
    }

    private static int runProfiles(final ProfileStoreService profileStore, final PrintStream output) {
        final OperationResult<List<ProfileEntry>> entriesResult = profileStore.listProfiles();
        if (entriesResult.isFailure()) {
            printError(output, entriesResult.getError());
            return 1;
        }
        if (entriesResult.getValue().isEmpty()) {
            output.println("no saved servers yet: run setup first.");
        }
        for (final ProfileEntry entry : entriesResult.getValue()) {
            final OperationResult<ServerProfile> profileResult = entry.profileResult();
            output.println((entry.isActive() ? "* " : "  ") + (profileResult.isSuccess()
                    ? profileResult.getValue().name()
                    : entry.id() + " (can't be used: " + profileResult.getError().getErrorMessage() + ")"));
        }
        return 0;
    }

    private static int runStatus(
            final ProfileStoreService profileStore,
            final Path composeFile,
            final CommandRunner commandRunner,
            final PrintStream output) {
        // Even without a running engine the status can answer "not configured", so the
        // command service is made anyway; it reports unreachable rather than failing.
        final OperationResult<RuntimeDetection> detectionResult =
                new ContainerRuntimeService(commandRunner).detectRuntime();
        final ContainerCommandService containerCommands = new ContainerCommandService(
                commandRunner,
                detectionResult.isSuccess() ? detectionResult.getValue().composeCommand() : List.of(),
                composeFile);
        final OperationResult<ServerStatusDetail> statusResult =
                new ServerStatusService(profileStore, containerCommands).getServerStatus();
        if (statusResult.isFailure()) {
            printError(output, statusResult.getError());
            return 1;
        }
        final ServerStatusDetail status = statusResult.getValue();
        output.println("status: " + status.summary());
        if (status.isConfigured()) {
            final OperationResult<ServerProfile> profileResult = profileStore.loadActiveProfile();
            if (profileResult.isSuccess()) {
                output.println("server: " + profileResult.getValue().name());
            } else {
                printWarning(output, profileResult.getError());
            }
        }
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
            final ProfileStoreService profileStore,
            final Path composeFile,
            final CommandRunner commandRunner,
            final HeadlessInvocation invocation,
            final PrintStream output) {
        final OptionalInt memoryFlagGigabytes = invocation.memoryFlagGigabytes();
        final ProfilePackService profilePackService = new ProfilePackService(
                profileStore, PackResolutionService.createForConfigDirectory(appPaths.getConfigDirectory()));
        if (invocation.profileName().isPresent()) {
            final OperationResult<ServerProfile> switchResult = new ProfileSwitchService(
                    profileStore,
                    () -> containerCommands(composeFile, commandRunner)
                            .flatMap(ContainerCommandService::isContainerRunning),
                    new ComposeWriterService(isLinux()),
                    MemoryAllocationService.createForThisComputer(commandRunner),
                    profilePackService,
                    System.getenv())
                    .switchToProfile(invocation.profileName().get());
            if (switchResult.isFailure()) {
                printError(output, switchResult.getError());
                return 1;
            }
        }
        final OperationResult<ServerProfile> profileResult = profileStore.loadActiveProfile();
        if (profileResult.isFailure()) {
            printError(output, profileResult.getError());
            return 1;
        }
        output.println("server: " + profileResult.getValue().name());
        final OperationResult<ContainerCommandService> runningCheckCommands =
                containerCommands(composeFile, commandRunner);
        if (runningCheckCommands.isSuccess()) {
            final OperationResult<Boolean> runningResult = runningCheckCommands.getValue().isContainerRunning();
            if (runningResult.isSuccess() && runningResult.getValue()) {
                output.println("up: the server is already running. A new amount of RAM applies"
                        + " after down, then up.");
                return 0;
            }
        }
        final OperationResult<ServerProfile> readyResult = profilePackService.ensurePack(profileResult.getValue());
        if (readyResult.isFailure()) {
            printError(output, readyResult.getError());
            return 1;
        }
        final ServerProfile activeProfile = readyResult.getValue();
        final ServerSettings settings = activeProfile.settings();
        final ResolvedPack resolvedPack = activeProfile.pack().orElseThrow();
        final PackDefinition pack = resolvedPack.definition();
        final HostPaths hostPaths = profileStore.getHostPaths(activeProfile);
        final OperationResult<PreflightReport> preflightResult = new PreflightService(
                new ContainerRuntimeService(commandRunner),
                new EnvFileService(),
                MemoryAllocationService.createForThisComputer(commandRunner))
                .runPreflight(settings, pack, hostPaths, memoryFlagGigabytes);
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
                containerCommands(composeFile, commandRunner);
        if (commandsResult.isFailure()) {
            printError(output, commandsResult.getError());
            return 1;
        }
        profilePackService.findInstanceChange(activeProfile).ifPresent(change -> output.println(
                "note: " + change.describe(resolvedPack)
                        + (change.canApply() || change.needsRebuild()
                                ? " Apply it in the window, before the next start." : "")));
        final OperationResult<MemoryAllocation> memoryResult = new StartPreparationService(
                hostPaths,
                new ComposeWriterService(isLinux()),
                MemoryAllocationService.createForThisComputer(commandRunner),
                System.getenv())
                .prepareComposeFile(settings, resolvedPack, memoryFlagGigabytes);
        if (memoryResult.isFailure()) {
            printError(output, memoryResult.getError());
            return 1;
        }
        output.println("memory: " + memoryResult.getValue().gigabytes() + " GB ("
                + memoryResult.getValue().reason() + ")");
        output.println("ensuring the pack's server-files zip is cached and verified...");
        final OperationResult<String> keyResult = new EnvFileService()
                .readCurseForgeApiKey(hostPaths.serverDataDirectory().resolve(".env"));
        final OperationResult<Path> zipResult = keyResult.isFailure()
                ? OperationResult.failure(keyResult.getError())
                : keyResult.flatMap(storedKey -> new CurseForgeFileService(storedKey)
                        .ensureServerFilesZip(pack, hostPaths));
        if (zipResult.isFailure()) {
            printError(output, zipResult.getError());
            return 1;
        }
        final OperationResult<ServerFilesUnpackOutcome> unpackResult = new ServerFilesUnpackService(hostPaths)
                .unpackServerFiles(zipResult.getValue(), output::println);
        if (unpackResult.isFailure()) {
            printError(output, unpackResult.getError());
            return 1;
        }
        // After the unpack: the pack has its own voice chat config, which would replace the address.
        // A voice address that can't be set is a warning, never a reason not to start.
        final OperationResult<String> voiceResult = new VoiceChatAddressService(
                hostPaths,
                HostNameResolver.createSystemResolver(),
                commandRunner,
                commandsResult.getValue().getRuntimeBinary())
                .applyVoiceTunnelAddress(pack.hasVoiceChat(), settings.tunnelAddresses().voiceAddress());
        if (voiceResult.isFailure()) {
            printWarning(output, voiceResult.getError());
        } else if (!voiceResult.getValue().isBlank()) {
            output.println("voice chat: " + voiceResult.getValue());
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
                hostPaths.serverWorldDirectory(), containerCommands::sendConsoleCommand)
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
            final Path composeFile, final CommandRunner commandRunner, final PrintStream output) {
        final OperationResult<ContainerCommandService> commandsResult =
                containerCommands(composeFile, commandRunner);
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
            final Path composeFile, final CommandRunner commandRunner, final PrintStream output) {
        final OperationResult<ContainerCommandService> commandsResult =
                containerCommands(composeFile, commandRunner);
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
            final Path composeFile, final CommandRunner commandRunner) {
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
                composeFile));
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
