package io.github.lrobles917.servercraft.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * {@link ProcessCommandRunner} against real, tiny commands: the time limit holds even
 * while a command keeps its output open, and output and exit codes come back whole.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "uses sh")
class ProcessCommandRunnerTest {

    private final ProcessCommandRunner commandRunner = new ProcessCommandRunner();

    @Test
    void aCommandThatNeverFinishesIsStoppedAtItsTimeLimit() {
        final long startNanos = System.nanoTime();

        final OperationResult<CommandOutput> result =
                commandRunner.run(Duration.ofMillis(300), List.of("sh", "-c", "echo started; sleep 8"));

        final Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);
        assertTrue(result.isFailure());
        assertEquals("A command took too long", result.getError().getErrorTitle());
        assertTrue(elapsed.compareTo(Duration.ofSeconds(4)) < 0, "took " + elapsed);
        assertTrue(result.getError().getTechnicalDetail().contains("started"),
                "the output so far helps to see where it got stuck");
    }

    @Test
    void outputAndExitCodeComeBackTogether() {
        final OperationResult<CommandOutput> result = commandRunner.run(
                Duration.ofSeconds(10), List.of("sh", "-c", "echo out; echo err >&2; exit 3"));

        assertTrue(result.isSuccess());
        assertEquals(3, result.getValue().exitCode());
        assertEquals("out\nerr\n", result.getValue().output());
    }

    @Test
    void outputLargerThanAPipeBufferDoesNotBlockTheCommand() {
        final OperationResult<CommandOutput> result = commandRunner.run(
                Duration.ofSeconds(10), List.of("sh", "-c", "head -c 300000 /dev/zero | tr '\\0' x"));

        assertTrue(result.isSuccess());
        assertEquals(300_000, result.getValue().output().length());
    }

    @Test
    void aMissingProgramIsAReadableError() {
        final OperationResult<CommandOutput> result = commandRunner.run(
                Duration.ofSeconds(1), List.of("servercraft-no-such-program"));

        assertTrue(result.isFailure());
        assertEquals("The command could not be started", result.getError().getErrorTitle());
    }
}
