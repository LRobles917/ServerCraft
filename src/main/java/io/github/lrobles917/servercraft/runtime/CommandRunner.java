package io.github.lrobles917.servercraft.runtime;

import java.time.Duration;
import java.util.List;

import io.github.lrobles917.servercraft.core.OperationResult;

/**
 * Runs one command with a timeout and reports its output — the seam every container
 * call goes through, so services stay unit-testable with a fake runner and the real
 * one stays swappable per OS. Implementations never throw.
 */
@FunctionalInterface
public interface CommandRunner {

    /**
     * @param timeout how long the command may run before it is killed
     * @param command the command and its arguments, e.g. {@code [podman, --version]}
     * @return the exit code and combined output, or a readable error
     */
    OperationResult<CommandOutput> run(Duration timeout, List<String> command);
}
