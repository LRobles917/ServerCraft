package io.github.lrobles917.servercraft.core;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Runs blocking Service calls off the UI thread and hands their result back on the UI
 * thread, so the window never freezes. Anything the work throws becomes a failed
 * {@link OperationResult}.
 */
public final class BackgroundTaskRunner implements AutoCloseable {

    private final ExecutorService backgroundExecutor;
    private final Executor uiThreadExecutor;

    /**
     * @param uiThreadExecutor runs result handlers on the UI thread ({@code Platform::runLater} in the app)
     */
    public BackgroundTaskRunner(final Executor uiThreadExecutor) {
        this.uiThreadExecutor = Objects.requireNonNull(uiThreadExecutor, "uiThreadExecutor");
        this.backgroundExecutor = Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * @param backgroundWork the blocking call, run on a background thread
     * @param resultHandler  receives the result on the UI thread
     */
    public <T> void runInBackground(
            final Supplier<OperationResult<T>> backgroundWork,
            final Consumer<OperationResult<T>> resultHandler) {
        Objects.requireNonNull(backgroundWork, "backgroundWork");
        Objects.requireNonNull(resultHandler, "resultHandler");
        try {
            backgroundExecutor.execute(() -> {
                final OperationResult<T> workResult = runWorkSafely(backgroundWork);
                uiThreadExecutor.execute(() -> resultHandler.accept(workResult));
            });
        } catch (final RejectedExecutionException shuttingDownException) {
            // The launcher is closing; there is no screen left to report to.
        }
    }

    /**
     * Runs the work on the calling thread and turns anything it throws into a failure.
     */
    static <T> OperationResult<T> runWorkSafely(final Supplier<OperationResult<T>> backgroundWork) {
        try {
            final OperationResult<T> workResult = backgroundWork.get();
            if (workResult == null) {
                return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(
                        new IllegalStateException("background work returned null instead of a result")));
            }
            return workResult;
        } catch (final Throwable unexpectedThrowable) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(unexpectedThrowable));
        }
    }

    /**
     * Stops accepting work and interrupts what is still running.
     */
    @Override
    public void close() {
        backgroundExecutor.shutdownNow();
    }
}
