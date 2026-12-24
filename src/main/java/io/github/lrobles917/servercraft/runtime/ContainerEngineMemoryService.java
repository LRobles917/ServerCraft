package io.github.lrobles917.servercraft.runtime;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;

/**
 * How much memory the container engine has in total. On Windows and macOS the engine runs
 * in a virtual machine with its own, smaller share of the PC's memory (half of it by
 * default with Docker Desktop on WSL2), and the server has to fit in that share (#31).
 */
public final class ContainerEngineMemoryService implements Service {

    private static final Duration ENGINE_TIMEOUT = Duration.ofSeconds(10);

    private final CommandRunner commandRunner;
    private final ContainerRuntimeService runtimeService;

    /**
     * @param commandRunner  asks the engine, injectable for tests
     * @param runtimeService finds which runtime the server uses
     */
    public ContainerEngineMemoryService(
            final CommandRunner commandRunner, final ContainerRuntimeService runtimeService) {
        this.commandRunner = Objects.requireNonNull(commandRunner, "commandRunner");
        this.runtimeService = Objects.requireNonNull(runtimeService, "runtimeService");
    }

    /**
     * @return the engine's total memory in bytes, or empty when no engine answers; never
     *         throws
     */
    public OptionalLong readTotalMemoryBytes() {
        final OperationResult<RuntimeDetection> detectionResult = runtimeService.detectRuntime();
        if (detectionResult.isFailure() || !detectionResult.getValue().isAvailable()) {
            return OptionalLong.empty();
        }
        final String runtimeBinary = detectionResult.getValue().runtimeName();
        final String memoryField = "podman".equals(runtimeBinary) ? "{{.Host.MemTotal}}" : "{{.MemTotal}}";
        final OperationResult<CommandOutput> infoResult = commandRunner.run(
                ENGINE_TIMEOUT, List.of(runtimeBinary, "info", "--format", memoryField));
        if (infoResult.isFailure() || infoResult.getValue().exitCode() != 0) {
            return OptionalLong.empty();
        }
        return parseMemoryBytes(infoResult.getValue().output());
    }

    /**
     * @param infoOutput what {@code info} printed; warnings may surround the number, and a
     *                   closed Docker prints 0
     * @return the first line that is a positive number, or empty
     */
    static OptionalLong parseMemoryBytes(final String infoOutput) {
        return infoOutput.lines()
                .map(String::trim)
                .filter(line -> line.matches("[1-9]\\d{0,17}"))
                .mapToLong(Long::parseLong)
                .findFirst();
    }
}
