package io.github.lrobles917.servercraft.runtime;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Runs commands as real processes: combined output, hard timeout, and errors that read
 * as messages instead of stack traces. The output is read on its own thread, because a
 * command that hangs keeps its output open, and reading it to the end first would wait
 * forever (#37).
 */
public final class ProcessCommandRunner implements CommandRunner {

    /**
     * How long to wait for the last output once the command is over. Only reached when
     * something the command started still holds the output open.
     */
    private static final Duration LAST_OUTPUT_WAIT = Duration.ofSeconds(5);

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
        final ByteArrayOutputStream collectedOutput = new ByteArrayOutputStream();
        final Thread outputReader = Thread.ofVirtual().start(
                () -> collectOutput(process.getInputStream(), collectedOutput));
        try {
            final boolean finishedInTime = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finishedInTime) {
                stopWithDescendants(process);
            }
            outputReader.join(LAST_OUTPUT_WAIT);
            final String output = collectedOutput.toString(StandardCharsets.UTF_8);
            if (!finishedInTime) {
                return OperationResult.failure(new UserFacingError(
                        "A command took too long",
                        "'" + command.getFirst() + "' did not finish in time and was stopped.",
                        String.join(" ", command) + (output.isBlank() ? "" : "\n" + output.trim()),
                        "Try again; if it keeps happening, restart the container runtime."));
            }
            return OperationResult.success(new CommandOutput(process.exitValue(), output));
        } catch (final InterruptedException interruptedWait) {
            Thread.currentThread().interrupt();
            stopWithDescendants(process);
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(interruptedWait));
        }
    }

    private static void collectOutput(final InputStream commandOutput, final ByteArrayOutputStream collectedOutput) {
        try (commandOutput) {
            commandOutput.transferTo(collectedOutput);
        } catch (final IOException ignoredClosedOutput) {
            // The command was stopped; what it printed so far is kept.
        }
    }

    /**
     * {@code podman compose} hands its work to podman-compose, so stopping only the
     * command itself would leave the part that hangs running.
     */
    private static void stopWithDescendants(final Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }
}
