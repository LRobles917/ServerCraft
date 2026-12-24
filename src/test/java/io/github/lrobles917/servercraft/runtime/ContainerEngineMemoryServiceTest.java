package io.github.lrobles917.servercraft.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;

/**
 * {@link ContainerEngineMemoryService}: the right question per runtime, and no number
 * when the engine doesn't answer.
 */
class ContainerEngineMemoryServiceTest {

    private static OptionalLong readMemory(
            final String runtimeBinary, final String memoryField, final CommandOutput infoAnswer) {
        final CommandRunner runner = (timeout, command) -> {
            if (!command.getFirst().equals(runtimeBinary)) {
                return OperationResult.success(new CommandOutput(1, "not installed"));
            }
            return OperationResult.success(
                    command.equals(List.of(runtimeBinary, "info", "--format", memoryField))
                            ? infoAnswer
                            : new CommandOutput(0, runtimeBinary + " version 1.2.3"));
        };
        return new ContainerEngineMemoryService(runner, new ContainerRuntimeService(runner, "Windows 11"))
                .readTotalMemoryBytes();
    }

    @Test
    void readsDockersAndPodmansTotalMemory() {
        assertEquals(OptionalLong.of(8_254_390_272L),
                readMemory("docker", "{{.MemTotal}}", new CommandOutput(0, "8254390272\r\n")));
        assertEquals(OptionalLong.of(33_486_135_296L),
                readMemory("podman", "{{.Host.MemTotal}}", new CommandOutput(0, "33486135296\n")));
    }

    @Test
    void warningsAroundTheNumberAreSkipped() {
        assertEquals(OptionalLong.of(8_254_390_272L), readMemory("docker", "{{.MemTotal}}",
                new CommandOutput(0, "WARNING: No swap limit support\n8254390272\n")));
    }

    @Test
    void aClosedDockerGivesNoNumber() {
        assertEquals(OptionalLong.empty(), readMemory("docker", "{{.MemTotal}}",
                new CommandOutput(1, "0\nfailed to connect to the docker API")));
        assertEquals(OptionalLong.empty(), readMemory("docker", "{{.MemTotal}}", new CommandOutput(0, "0\n")));
    }
}
