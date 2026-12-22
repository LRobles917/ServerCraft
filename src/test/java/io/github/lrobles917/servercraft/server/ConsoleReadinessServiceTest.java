package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import org.junit.jupiter.api.Test;

/**
 * {@link ConsoleReadinessService}: waits until {@code list} answers, gives up at the
 * limit or when the container is seen stopped twice in a row, and never really sleeps
 * in a test.
 */
class ConsoleReadinessServiceTest {

    private static final Duration POLL_INTERVAL = Duration.ofSeconds(5);
    private static final OperationResult<String> NOT_READY = OperationResult.failure(
            new UserFacingError("rcon", "connection refused", "", ""));

    private final List<Duration> pauses = new ArrayList<>();
    private final List<String> sentCommands = new ArrayList<>();

    private ConsoleReadinessService serviceWith(
            final Deque<OperationResult<Boolean>> runningAnswers,
            final Deque<OperationResult<String>> consoleAnswers,
            final Duration waitLimit) {
        return new ConsoleReadinessService(
                () -> runningAnswers.size() > 1 ? runningAnswers.removeFirst() : runningAnswers.getFirst(),
                consoleCommand -> {
                    sentCommands.add(consoleCommand);
                    return consoleAnswers.size() > 1 ? consoleAnswers.removeFirst() : consoleAnswers.getFirst();
                },
                pauses::add,
                POLL_INTERVAL,
                waitLimit);
    }

    @Test
    void answersOnceTheConsoleDoes() {
        final ConsoleReadinessService service = serviceWith(
                new ArrayDeque<>(List.of(OperationResult.success(true))),
                new ArrayDeque<>(List.of(NOT_READY, NOT_READY, OperationResult.success("There are 0 of a max"))),
                Duration.ofMinutes(10));

        final OperationResult<Duration> readyResult = service.waitForConsole();

        assertTrue(readyResult.isSuccess(), readyResult.toString());
        assertEquals(Duration.ofSeconds(10), readyResult.getValue());
        assertEquals(List.of(POLL_INTERVAL, POLL_INTERVAL), pauses);
        assertEquals(List.of("list", "list", "list"), sentCommands);
    }

    @Test
    void anAlreadyReadyConsoleNeedsNoWait() {
        final ConsoleReadinessService service = serviceWith(
                new ArrayDeque<>(List.of(OperationResult.success(true))),
                new ArrayDeque<>(List.of(OperationResult.success("There are 0 of a max"))),
                Duration.ofMinutes(10));

        final OperationResult<Duration> readyResult = service.waitForConsole();

        assertEquals(Duration.ZERO, readyResult.getValue());
        assertEquals(List.of(), pauses);
    }

    @Test
    void givesUpAtTheLimit() {
        final ConsoleReadinessService service = serviceWith(
                new ArrayDeque<>(List.of(OperationResult.success(true))),
                new ArrayDeque<>(List.of(NOT_READY)),
                Duration.ofSeconds(20));

        final OperationResult<Duration> readyResult = service.waitForConsole();

        assertTrue(readyResult.isFailure());
        assertEquals("The server did not answer in time", readyResult.getError().getErrorTitle());
        assertEquals(4, pauses.size(), "20 s at 5 s a check is four pauses, then one last check");
    }

    @Test
    void aContainerSeenStoppedTwiceInARowEndsTheWait() {
        final ConsoleReadinessService service = serviceWith(
                new ArrayDeque<>(List.of(
                        OperationResult.success(true),
                        OperationResult.success(false),
                        OperationResult.success(false))),
                new ArrayDeque<>(List.of(NOT_READY)),
                Duration.ofMinutes(10));

        final OperationResult<Duration> readyResult = service.waitForConsole();

        assertTrue(readyResult.isFailure());
        assertEquals("The server stopped while starting", readyResult.getError().getErrorTitle());
        assertEquals(List.of("list"), sentCommands, "a stopped container is not asked");
    }

    @Test
    void aSingleRestartBlipKeepsWaiting() {
        final ConsoleReadinessService service = serviceWith(
                new ArrayDeque<>(List.of(
                        OperationResult.success(false),
                        OperationResult.success(true))),
                new ArrayDeque<>(List.of(OperationResult.success("There are 0 of a max"))),
                Duration.ofMinutes(10));

        final OperationResult<Duration> readyResult = service.waitForConsole();

        assertTrue(readyResult.isSuccess(), readyResult.toString());
        assertEquals(Duration.ofSeconds(5), readyResult.getValue());
    }

    @Test
    void anUnreachableRuntimeIsNotTakenAsAStop() {
        final OperationResult<Boolean> unreachable = OperationResult.failure(
                new UserFacingError("runtime", "podman did not answer", "", ""));
        final ConsoleReadinessService service = serviceWith(
                new ArrayDeque<>(List.of(unreachable, unreachable, unreachable, OperationResult.success(true))),
                new ArrayDeque<>(List.of(NOT_READY, NOT_READY, NOT_READY, OperationResult.success("ok"))),
                Duration.ofMinutes(10));

        final OperationResult<Duration> readyResult = service.waitForConsole();

        assertTrue(readyResult.isSuccess(), readyResult.toString());
        assertEquals(Duration.ofSeconds(15), readyResult.getValue());
    }

    @Test
    void anInterruptedWaitIsAReadableError() {
        final ConsoleReadinessService service = new ConsoleReadinessService(
                () -> OperationResult.success(true),
                ignoredCommand -> NOT_READY,
                ignoredPause -> {
                    throw new InterruptedException("shutting down");
                },
                POLL_INTERVAL,
                Duration.ofMinutes(10));

        final OperationResult<Duration> readyResult = service.waitForConsole();

        assertTrue(readyResult.isFailure());
        assertEquals("Waiting for the server was cancelled", readyResult.getError().getErrorTitle());
        assertTrue(Thread.interrupted(), "the interrupt is kept for the caller (and cleared here)");
    }
}
