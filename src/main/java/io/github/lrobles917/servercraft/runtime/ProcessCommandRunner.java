package io.github.lrobles917.servercraft.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Runs commands as real processes: combined output, hard timeout, and errors that read
 * as messages instead of stack traces.
 */
public final class ProcessCommandRunner implements CommandRunner {

    @Override
    public OperationResult<CommandOutput> run(final Duration timeout, final List<String> command) {
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(command, "command");
        if (command.isEmpty()) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(
                    new IllegalArgumentException("an empty command cannot run")));
        }
        final ProcessBuilder processBuilder = new ProcessBuilder(command);
        processBuilder.redirectErrorStream(true);
        final Process process;
        try {
            process = processBuilder.start();
        } catch (final IOException startException) {
            // "podman" not on PATH lands here: the launcher was not found.
            return OperationResult.failure(new UserFacingError(
                    "The command could not be started",
                    "'" + command.getFirst() + "' could not be run.",
                    startException.toString(),
                    "Install the program, or check that it is on the PATH."));
        }
        try {
            final String output = new String(
                    process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            final boolean finishedInTime = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finishedInTime) {
                process.destroyForcibly();
                return OperationResult.failure(new UserFacingError(
                        "A command took too long",
                        "'" + command.getFirst() + "' did not finish in time and was stopped.",
                        String.join(" ", command),
                        "Try again; if it keeps happening, restart the container runtime."));
            }
            return OperationResult.success(new CommandOutput(process.exitValue(), output));
        } catch (final IOException outputException) {
            process.destroyForcibly();
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(outputException));
        } catch (final InterruptedException interruptedWait) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(interruptedWait));
        }
    }
}
