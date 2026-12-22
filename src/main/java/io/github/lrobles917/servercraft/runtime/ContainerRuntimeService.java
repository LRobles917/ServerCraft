package io.github.lrobles917.servercraft.runtime;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;

/**
 * Finds the container runtime per OS and the Compose command that drives it: Podman or
 * Docker on Linux (Podman preferred, as the spike ran it), Docker Desktop on Windows
 * and macOS. When nothing answers, the detection says what to install instead — the
 * preflight (#5) shows that hint before Start.
 */
public final class ContainerRuntimeService implements Service {

    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(10);

    private final CommandRunner commandRunner;
    private final String operatingSystemName;

    /**
     * Uses the real OS name.
     */
    public ContainerRuntimeService(final CommandRunner commandRunner) {
        this(commandRunner, System.getProperty("os.name", ""));
    }

    /**
     * @param commandRunner       runs the probe commands, injectable for tests
     * @param operatingSystemName {@code System.getProperty("os.name")}, injected for tests
     */
    public ContainerRuntimeService(
            final CommandRunner commandRunner, final String operatingSystemName) {
        this.commandRunner = Objects.requireNonNull(commandRunner, "commandRunner");
        this.operatingSystemName = Objects.requireNonNull(operatingSystemName, "operatingSystemName");
    }

    /**
     * @return what this machine offers; never throws
     */
    public OperationResult<RuntimeDetection> detectRuntime() {
        final String podmanVersion = probeRuntime("podman");
        final String dockerVersion = probeRuntime("docker");
        final boolean preferPodman = !operatingSystemName.toLowerCase(java.util.Locale.ROOT).contains("win");
        final String chosenRuntime = preferPodman
                ? firstPresent(podmanVersion != null ? "podman" : null,
                        dockerVersion != null ? "docker" : null)
                : firstPresent(dockerVersion != null ? "docker" : null,
                        podmanVersion != null ? "podman" : null);
        if (chosenRuntime == null) {
            return OperationResult.success(new RuntimeDetection(
                    false, "none", "", List.of(), missingHintForThisOs()));
        }
        final String version = "podman".equals(chosenRuntime) ? podmanVersion : dockerVersion;
        final List<String> composeCommand = List.of(chosenRuntime, "compose");
        return OperationResult.success(new RuntimeDetection(
                true, chosenRuntime, version, composeCommand, missingHintForThisOs()));
    }

    private String probeRuntime(final String runtimeBinary) {
        final OperationResult<CommandOutput> probeResult =
                commandRunner.run(PROBE_TIMEOUT, List.of(runtimeBinary, "--version"));
        if (probeResult.isFailure() || probeResult.getValue().exitCode() != 0) {
            return null;
        }
        return probeResult.getValue().output().trim();
    }

    private static String firstPresent(final String preferred, final String fallback) {
        return preferred != null ? preferred : fallback;
    }

    private String missingHintForThisOs() {
        final String operatingSystem = operatingSystemName.toLowerCase(java.util.Locale.ROOT);
        if (operatingSystem.contains("win")) {
            return "Install Docker Desktop with the WSL2 backend: https://docs.docker.com/desktop/"
                    + "setup/install/windows-install/";
        }
        if (operatingSystem.contains("mac")) {
            return "Install Docker Desktop: https://docs.docker.com/desktop/setup/install/mac-install/"
                    + " (or Podman Desktop from https://podman-desktop.io).";
        }
        return "Install Podman and podman-compose, e.g. on Fedora:"
                + " sudo dnf install podman podman-compose";
    }
}
