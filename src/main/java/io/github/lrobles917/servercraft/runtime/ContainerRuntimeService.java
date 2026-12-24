package io.github.lrobles917.servercraft.runtime;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;

/**
 * Finds the container runtime per OS and the Compose command that drives it: Podman or
 * Docker on Linux (Podman preferred, as the spike ran it), Docker Desktop on Windows
 * and macOS. Being installed is not enough: Docker's command answers even while Docker
 * Desktop is closed, so its engine is asked too (#30). When something is missing or not
 * running, the detection says what to install or open, and the preflight (#5) shows that
 * before Start.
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
        final boolean preferPodman = !isWindows();
        final String chosenRuntime = preferPodman
                ? firstPresent(podmanVersion != null ? "podman" : null,
                        dockerVersion != null ? "docker" : null)
                : firstPresent(dockerVersion != null ? "docker" : null,
                        podmanVersion != null ? "podman" : null);
        if (chosenRuntime == null) {
            return OperationResult.success(new RuntimeDetection(
                    false, false, "none", "", List.of(),
                    "No container runtime was found (neither Podman nor Docker answers).",
                    missingHintForThisOs()));
        }
        final String version = "podman".equals(chosenRuntime) ? podmanVersion : dockerVersion;
        final List<String> composeCommand = List.of(chosenRuntime, "compose");
        if (!isEngineAnswering(chosenRuntime)) {
            return OperationResult.success(new RuntimeDetection(
                    true, false, chosenRuntime, version, composeCommand,
                    engineNameForThisOs(chosenRuntime) + " isn't running.",
                    startEngineHintForThisOs(chosenRuntime)));
        }
        return OperationResult.success(new RuntimeDetection(
                true, true, chosenRuntime, version, composeCommand, "", ""));
    }

    /**
     * Podman on Linux has no engine to ask: every command does its own work.
     */
    private boolean isEngineAnswering(final String runtimeBinary) {
        final boolean isPodman = "podman".equals(runtimeBinary);
        if (isPodman && !isWindows() && !isMac()) {
            return true;
        }
        final List<String> engineCommand = isPodman
                ? List.of("podman", "info", "--format", "{{.Version.Version}}")
                : List.of("docker", "version", "--format", "{{.Server.Version}}");
        final OperationResult<CommandOutput> engineResult = commandRunner.run(PROBE_TIMEOUT, engineCommand);
        return engineResult.isSuccess() && engineResult.getValue().exitCode() == 0;
    }

    private String engineNameForThisOs(final String runtimeBinary) {
        if ("podman".equals(runtimeBinary)) {
            return "Podman's virtual machine";
        }
        return isWindows() || isMac() ? "Docker Desktop" : "Docker";
    }

    private String startEngineHintForThisOs(final String runtimeBinary) {
        if ("podman".equals(runtimeBinary)) {
            return "Start it with 'podman machine start', then try again.";
        }
        if (isWindows() || isMac()) {
            return "Open Docker Desktop, wait until it says the engine is running, then try again.";
        }
        return "Start it with 'sudo systemctl start docker', then try again. If it already runs,"
                + " your user may not be allowed to use it: add it to the 'docker' group.";
    }

    private boolean isWindows() {
        return operatingSystemName.toLowerCase(Locale.ROOT).startsWith("windows");
    }

    private boolean isMac() {
        return operatingSystemName.toLowerCase(Locale.ROOT).contains("mac");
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
        if (isWindows()) {
            return "Install Docker Desktop with the WSL2 backend: https://docs.docker.com/desktop/"
                    + "setup/install/windows-install/";
        }
        if (isMac()) {
            return "Install Docker Desktop: https://docs.docker.com/desktop/setup/install/mac-install/"
                    + " (or Podman Desktop from https://podman-desktop.io).";
        }
        return "Install Podman and podman-compose, e.g. on Fedora:"
                + " sudo dnf install podman podman-compose";
    }
}
