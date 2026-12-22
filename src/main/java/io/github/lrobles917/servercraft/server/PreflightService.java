package io.github.lrobles917.servercraft.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.DatagramSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.runtime.ContainerRuntimeService;
import io.github.lrobles917.servercraft.runtime.RuntimeDetection;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;

/**
 * The checks before Start, shown as plain messages in the window: the runtime and its
 * Compose command, the API key, the memory against free RAM (a warning, not a stop),
 * the ports, and whether the server-files zip still needs its download. Every finding
 * comes with what to do about it.
 */
public final class PreflightService implements Service {

    private final ContainerRuntimeService runtimeService;
    private final EnvFileService envFileService;
    private final MemoryAllocationService memoryService;
    private final PackResolutionService packResolutionService;

    /**
     * @param runtimeService        finds the container runtime
     * @param envFileService        reads the stored API key
     * @param memoryService         the RAM rules from #10
     * @param packResolutionService resolves the pack, whose server-files zip is checked
     */
    public PreflightService(
            final ContainerRuntimeService runtimeService,
            final EnvFileService envFileService,
            final MemoryAllocationService memoryService,
            final PackResolutionService packResolutionService) {
        this.runtimeService = Objects.requireNonNull(runtimeService, "runtimeService");
        this.envFileService = Objects.requireNonNull(envFileService, "envFileService");
        this.memoryService = Objects.requireNonNull(memoryService, "memoryService");
        this.packResolutionService = Objects.requireNonNull(
                packResolutionService, "packResolutionService");
    }

    /**
     * @param settings  the settings Start would run with
     * @param hostPaths where the generated server's files live
     * @return every finding, with Startable meaning no blocker; never throws
     */
    public OperationResult<PreflightReport> runPreflight(
            final ServerSettings settings, final HostPaths hostPaths) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(hostPaths, "hostPaths");
        final List<PreflightIssue> issues = new ArrayList<>();
        checkRuntime(issues);
        checkComposeFile(hostPaths, issues);
        checkApiKey(hostPaths, issues);
        checkServerFilesZip(settings, hostPaths, issues);
        checkMemory(settings, issues);
        checkPorts(settings, issues);
        return OperationResult.success(new PreflightReport(issues));
    }

    private void checkRuntime(final List<PreflightIssue> issues) {
        final OperationResult<RuntimeDetection> detectionResult = runtimeService.detectRuntime();
        if (detectionResult.isFailure()) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.BLOCKING,
                    "The container runtime could not be checked: "
                            + detectionResult.getError().getErrorMessage(),
                    "Read the technical detail, then try again."));
            return;
        }
        final RuntimeDetection detection = detectionResult.getValue();
        if (!detection.isAvailable()) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.BLOCKING,
                    "No container runtime was found (neither Podman nor Docker answers).",
                    detection.missingHint()));
        }
    }

    private static void checkComposeFile(final HostPaths hostPaths, final List<PreflightIssue> issues) {
        if (!Files.isRegularFile(hostPaths.serverDataDirectory().resolve("compose.yaml"))) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.BLOCKING,
                    "The server's compose.yaml is missing.",
                    "Open Settings and save once; ServerCraft generates it there."));
        }
    }

    private void checkApiKey(final HostPaths hostPaths, final List<PreflightIssue> issues) {
        final OperationResult<String> keyResult =
                envFileService.readCurseForgeApiKey(hostPaths.serverDataDirectory().resolve(".env"));
        if (keyResult.isFailure() || keyResult.getValue().isBlank()) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.BLOCKING,
                    keyResult.isSuccess()
                            ? "The CurseForge API key is not set."
                            : "The .env file could not be read: " + keyResult.getError().getErrorMessage(),
                    "Open Settings and paste your own key; it is stored in the server's .env."));
        }
    }

    private void checkServerFilesZip(
            final ServerSettings settings, final HostPaths hostPaths, final List<PreflightIssue> issues) {
        final OperationResult<io.github.lrobles917.servercraft.pack.ResolvedPack> packResult =
                packResolutionService.resolvePack(settings.instanceDirectory());
        if (packResult.isFailure()) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.BLOCKING,
                    "The pack could not be resolved: " + packResult.getError().getErrorMessage(),
                    packResult.getError().getSuggestedAction()));
            return;
        }
        final Path zipFile = hostPaths.serverCacheDirectory().resolve("downloads")
                .resolve(String.valueOf(packResult.getValue().profile().serverFilesFileId()))
                .resolve("server-files.zip");
        if (!Files.isRegularFile(zipFile)) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.WARNING,
                    "The pack's server-files zip is not cached yet.",
                    "Start will download it (about 297 MB) and check its SHA-1."));
        }
    }

    private void checkMemory(final ServerSettings settings, final List<PreflightIssue> issues) {
        final OperationResult<io.github.lrobles917.servercraft.settings.MemoryAllocation> memoryResult =
                memoryService.resolveMemoryAllocation(
                        settings.memoryGigabytes(), System.getenv(), OptionalInt.empty());
        if (memoryResult.isFailure()) {
            return;
        }
        final int memoryGigabytes = memoryResult.getValue().gigabytes();
        final OptionalLong freeKiB = memoryService.getMemAvailableKiB();
        if (freeKiB.isPresent()) {
            final long freeGiB = freeKiB.getAsLong() / (1024L * 1024L);
            if (memoryGigabytes + 2 > freeGiB) {
                issues.add(new PreflightIssue(
                        PreflightSeverity.WARNING,
                        memoryGigabytes + " GB of RAM may not fit: only about "
                                + freeGiB + " GB is free.",
                        "Close the game client, lower the memory in the server screen, or continue anyway."));
            }
        }
        if (memoryGigabytes < 6) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.WARNING,
                    "Vault Hunters is likely to lag or crash below 6 GB (" + memoryGigabytes
                            + " GB chosen).",
                    "Raise the memory in the server screen if this PC has room."));
        }
    }

    private static void checkPorts(final ServerSettings settings, final List<PreflightIssue> issues) {
        try (ServerSocket gameProbe = new ServerSocket(settings.gamePort())) {
            // Binding is the probe; a bound socket means the port was free.
            if (!gameProbe.isBound()) {
                issues.add(new PreflightIssue(
                        PreflightSeverity.BLOCKING,
                        "The game port " + settings.gamePort() + " (TCP) could not be probed.",
                        "Start again; if it keeps happening, change the port in the settings file."));
            }
        } catch (final IOException gamePortBusy) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.BLOCKING,
                    "The game port " + settings.gamePort() + " (TCP) is already in use.",
                    "Close what holds it, or change the port in the settings file."));
        }
        try (DatagramSocket ignoredVoiceProbe = new DatagramSocket(settings.voicePort())) {
            if (!ignoredVoiceProbe.isBound()) {
                issues.add(new PreflightIssue(
                        PreflightSeverity.BLOCKING,
                        "The voice chat port " + settings.voicePort() + " (UDP) could not be probed.",
                        "Start again; if it keeps happening, change the port in the settings file."));
            }
        } catch (final IOException voicePortBusy) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.BLOCKING,
                    "The voice chat port " + settings.voicePort() + " (UDP) is already in use.",
                    "Close what holds it, or change the port in the settings file."));
        }
    }
}
