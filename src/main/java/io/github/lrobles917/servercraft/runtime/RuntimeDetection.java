package io.github.lrobles917.servercraft.runtime;

import java.util.List;

/**
 * The container runtime this machine offers, as the launcher needs it: which binary to
 * call, which Compose command drives it, and — when there is none — what to install.
 *
 * @param isAvailable     false when neither Podman nor Docker answers
 * @param runtimeName      "podman", "docker", or "none"
 * @param version         the runtime's own version line, for the window's status area
 * @param composeCommand  the Compose invocation base, e.g. {@code [podman, compose]} or
 *                        {@code [docker, compose]}; empty when nothing is available
 * @param missingHint     what to install when nothing is available, per OS
 */
public record RuntimeDetection(
        boolean isAvailable,
        String runtimeName,
        String version,
        List<String> composeCommand,
        String missingHint) {

    public RuntimeDetection {
        composeCommand = List.copyOf(composeCommand);
    }
}
