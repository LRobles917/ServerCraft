package io.github.lrobles917.servercraft.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

/**
 * {@link BackgroundTaskRunner}: blocking work happens off the calling thread, results
 * arrive on the injected thread, and thrown work becomes a failed result.
 */
class BackgroundTaskRunnerTest {

    private static final long HANDLER_TIMEOUT_SECONDS = 5;

    @Test
    void runInBackgroundHandsTheResultToTheHandler() throws InterruptedException {
        final CountDownLatch handlerLatch = new CountDownLatch(1);
        final List<OperationResult<String>> receivedResults = new CopyOnWriteArrayList<>();
        try (BackgroundTaskRunner runner = new BackgroundTaskRunner(Runnable::run)) {
            runner.runInBackground(() -> OperationResult.success("done"), result -> {
                receivedResults.add(result);
                handlerLatch.countDown();
            });
        }

        assertTrue(handlerLatch.await(HANDLER_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                "the result handler did not run");
        assertEquals(1, receivedResults.size());
        assertTrue(receivedResults.getFirst().isSuccess());
        assertEquals("done", receivedResults.getFirst().getValue());
    }

    @Test
    void workThatThrowsBecomesAFailure() throws InterruptedException {
        final CountDownLatch handlerLatch = new CountDownLatch(1);
        final List<OperationResult<String>> receivedResults = new CopyOnWriteArrayList<>();
        try (BackgroundTaskRunner runner = new BackgroundTaskRunner(Runnable::run)) {
            final Supplier<OperationResult<String>> throwingWork = () -> {
                throw new IllegalStateException("boom");
            };
            runner.runInBackground(throwingWork, result -> {
                receivedResults.add(result);
                handlerLatch.countDown();
            });
        }

        assertTrue(handlerLatch.await(HANDLER_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                "the result handler did not run");
        assertTrue(receivedResults.getFirst().isFailure());
        assertEquals("Something went wrong", receivedResults.getFirst().getError().getErrorTitle());
        assertTrue(receivedResults.getFirst().getError().getTechnicalDetail().contains("boom"));
    }

    @Test
    void workThatReturnsNullBecomesAFailure() throws InterruptedException {
        final CountDownLatch handlerLatch = new CountDownLatch(1);
        final List<OperationResult<String>> receivedResults = new CopyOnWriteArrayList<>();
        try (BackgroundTaskRunner runner = new BackgroundTaskRunner(Runnable::run)) {
            final Supplier<OperationResult<String>> nullWork = () -> null;
            runner.runInBackground(nullWork, result -> {
                receivedResults.add(result);
                handlerLatch.countDown();
            });
        }

        assertTrue(handlerLatch.await(HANDLER_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                "the result handler did not run");
        assertTrue(receivedResults.getFirst().isFailure());
    }
}
