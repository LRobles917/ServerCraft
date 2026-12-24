package io.github.lrobles917.servercraft.runtime;

import java.util.List;

/**
 * The container runtime this machine offers, as the launcher needs it: which binary to
 * call, which Compose command drives it, and, when it can't be used right now, what is
 * wrong and what to do about it.
 *
 * @param isAvailable     false when neither Podman nor Docker is installed
 * @param isEngineRunning false when nothing is installed, or when the runtime is
 *                        installed but its engine doesn't answer (Docker Desktop closed)
 * @param runtimeName     "podman", "docker", or "none"
 * @param version         the runtime's own version line, for the window's status area
 * @param composeCommand  the Compose invocation base, e.g. {@code [podman, compose]} or
 *                        {@code [docker, compose]}; empty when nothing is installed
 * @param problemMessage  what is wrong, in one sentence; empty when the engine runs
 * @param problemHint     what to install or start; empty when the engine runs
 */
public record RuntimeDetection(
        boolean isAvailable,
        boolean isEngineRunning,
        String runtimeName,
        String version,
        List<String> composeCommand,
        String problemMessage,
        String problemHint) {

    public RuntimeDetection {
        composeCommand = List.copyOf(composeCommand);
    }
}
