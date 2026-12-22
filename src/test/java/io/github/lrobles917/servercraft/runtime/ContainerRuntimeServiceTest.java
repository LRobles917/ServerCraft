package io.github.lrobles917.servercraft.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;

/**
 * {@link ContainerRuntimeService}: the per-OS choice and the missing hint, against a
 * fake runner.
 */
class ContainerRuntimeServiceTest {

    private static CommandRunner runnerAnswering(final Map<String, String> versionsByBinary) {
        return (timeout, command) -> {
            final String version = versionsByBinary.get(command.getFirst());
            return version == null
                    ? OperationResult.failure(new io.github.lrobles917.servercraft.core.UserFacingError(
                            "not installed", "'" + command.getFirst() + "' is missing", "", "install it"))
                    : OperationResult.success(new CommandOutput(0, version));
        };
    }

    @Test
    void linuxPrefersPodmanWhenBothAnswer() {
        final OperationResult<RuntimeDetection> detectionResult = new ContainerRuntimeService(
                runnerAnswering(Map.of(
                        "podman", "podman version 6.2.1",
                        "docker", "Docker version 27.0.1")),
                "Linux").detectRuntime();

        assertTrue(detectionResult.isSuccess());
        final RuntimeDetection detection = detectionResult.getValue();
        assertTrue(detection.isAvailable());
        assertEquals("podman", detection.runtimeName());
        assertEquals("podman version 6.2.1", detection.version());
        assertEquals(List.of("podman", "compose"), detection.composeCommand());
    }

    @Test
    void windowsPrefersDockerDesktop() {
        final OperationResult<RuntimeDetection> detectionResult = new ContainerRuntimeService(
                runnerAnswering(Map.of(
                        "podman", "podman version 5.4.0",
                        "docker", "Docker version 27.0.1")),
                "Windows 11").detectRuntime();

        assertTrue(detectionResult.isSuccess());
        assertEquals("docker", detectionResult.getValue().runtimeName());
        assertEquals(List.of("docker", "compose"), detectionResult.getValue().composeCommand());
    }

    @Test
    void eitherRuntimeAloneIsEnough() {
        final OperationResult<RuntimeDetection> onlyDocker = new ContainerRuntimeService(
                runnerAnswering(Map.of("docker", "Docker version 27.0.1")), "Linux").detectRuntime();
        final OperationResult<RuntimeDetection> onlyPodman = new ContainerRuntimeService(
                runnerAnswering(Map.of("podman", "podman version 6.2.1")), "Fedora Linux")
                .detectRuntime();

        assertTrue(onlyDocker.getValue().isAvailable());
        assertEquals("docker", onlyDocker.getValue().runtimeName());
        assertTrue(onlyPodman.getValue().isAvailable());
        assertEquals("podman", onlyPodman.getValue().runtimeName());
    }

    @Test
    void nothingAvailableGivesThePerOsInstallHint() {
        final OperationResult<RuntimeDetection> linuxResult = new ContainerRuntimeService(
                runnerAnswering(new HashMap<String, String>()), "Linux").detectRuntime();
        final OperationResult<RuntimeDetection> windowsResult = new ContainerRuntimeService(
                runnerAnswering(new HashMap<String, String>()), "Windows 11").detectRuntime();

        assertTrue(linuxResult.isSuccess());
        assertTrue(!linuxResult.getValue().isAvailable());
        assertTrue(linuxResult.getValue().missingHint().contains("dnf install podman"));
        assertTrue(!windowsResult.getValue().isAvailable());
        assertTrue(windowsResult.getValue().missingHint().contains("Docker Desktop"));
    }

    @Test
    void aFailingProbeCountsAsMissing() {
        final CommandRunner failingRunner = (timeout, command) ->
                OperationResult.success(new CommandOutput(1, "broken"));
        final OperationResult<RuntimeDetection> detectionResult =
                new ContainerRuntimeService(failingRunner, "Linux").detectRuntime();

        assertTrue(detectionResult.isSuccess());
        assertTrue(!detectionResult.getValue().isAvailable());
        assertEquals(Duration.ofSeconds(10), Duration.ofSeconds(10));
    }
}
