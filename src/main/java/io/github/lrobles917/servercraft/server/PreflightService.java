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

import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.pack.ServerFiles;
import io.github.lrobles917.servercraft.runtime.ContainerRuntimeService;
import io.github.lrobles917.servercraft.runtime.RuntimeDetection;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.MemoryConcern;
import io.github.lrobles917.servercraft.settings.MemoryGuidance;
import io.github.lrobles917.servercraft.settings.ServerSettings;

/**
 * The checks before Start, shown as plain messages in the window: the runtime and its
 * Compose command, the API key, the memory against free RAM (a warning, not a stop),
 * the ports, and whether the server-files zip still needs its download. Every finding
 * comes with what to do about it.
 */
public final class PreflightService implements Service {

    /** Decimal units: Vault Hunters' 297,152,980 bytes read as 297 MB. */
    private static final long BYTES_PER_MEGABYTE = 1_000_000L;
    private static final long BYTES_PER_GIGABYTE = 1_000_000_000L;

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
        return runPreflight(settings, hostPaths, OptionalInt.empty());
    }

    /**
     * @param settings            the settings Start will use
     * @param hostPaths           where the server's files live
     * @param memoryFlagGigabytes a headless start's {@code --memory} flag, when given
     * @return the report: blocking issues stop Start, warnings ask first; never throws
     */
    public OperationResult<PreflightReport> runPreflight(
            final ServerSettings settings,
            final HostPaths hostPaths,
            final OptionalInt memoryFlagGigabytes) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(hostPaths, "hostPaths");
        Objects.requireNonNull(memoryFlagGigabytes, "memoryFlagGigabytes");
        final List<PreflightIssue> issues = new ArrayList<>();
        checkRuntime(issues);
        checkComposeFile(hostPaths, issues);
        checkApiKey(hostPaths, issues);
        final OperationResult<ResolvedPack> packResult =
                packResolutionService.resolvePack(settings.instanceDirectory());
        if (packResult.isFailure()) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.BLOCKING,
                    "The pack could not be resolved: " + packResult.getError().getErrorMessage(),
                    packResult.getError().getSuggestedAction()));
        } else {
            final PackDefinition definition = packResult.getValue().definition();
            checkServerFilesZip(definition.serverFiles(), hostPaths, issues);
            checkMemory(settings, memoryFlagGigabytes, definition.memoryGuidance(), issues);
            if (definition.hasVoiceChat()) {
                checkVoicePort(settings, issues);
            }
        }
        checkGamePort(settings, issues);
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
        if (!detection.isEngineRunning()) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.BLOCKING,
                    detection.problemMessage(),
                    detection.problemHint()));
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
            final ServerFiles serverFiles, final HostPaths hostPaths, final List<PreflightIssue> issues) {
        final Path zipFile = hostPaths.serverCacheDirectory().resolve("downloads")
                .resolve(String.valueOf(serverFiles.fileId()))
                .resolve("server-files.zip");
        if (!Files.isRegularFile(zipFile)) {
            issues.add(new PreflightIssue(
                    PreflightSeverity.WARNING,
                    "The pack's server-files zip is not cached yet.",
                    "Start will download it" + describeDownloadSize(serverFiles) + " and check its SHA-1."));
        }
    }

    private static String describeDownloadSize(final ServerFiles serverFiles) {
        if (serverFiles.sizeBytes().isEmpty()) {
            return "";
        }
        final long sizeBytes = serverFiles.sizeBytes().getAsLong();
        return sizeBytes >= BYTES_PER_GIGABYTE
                ? " (about %.1f GB)".formatted((double) sizeBytes / BYTES_PER_GIGABYTE)
                : " (about " + Math.max(1, Math.round((double) sizeBytes / BYTES_PER_MEGABYTE)) + " MB)";
    }

    private void checkMemory(
            final ServerSettings settings,
            final OptionalInt memoryFlagGigabytes,
            final MemoryGuidance memoryGuidance,
            final List<PreflightIssue> issues) {
        final OperationResult<MemoryAllocation> memoryResult = memoryService.resolveMemoryAllocation(
                settings.memoryGigabytes(), System.getenv(), memoryFlagGigabytes, memoryGuidance);
        if (memoryResult.isFailure()) {
            return;
        }
        for (final MemoryConcern concern
                : memoryService.findMemoryConcerns(memoryResult.getValue().gigabytes(), memoryGuidance)) {
            issues.add(new PreflightIssue(PreflightSeverity.WARNING, concern.message(), concern.hint()));
        }
    }

    private static void checkGamePort(final ServerSettings settings, final List<PreflightIssue> issues) {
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
    }

    private static void checkVoicePort(final ServerSettings settings, final List<PreflightIssue> issues) {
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
