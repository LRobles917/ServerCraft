package io.github.lrobles917.servercraft.server;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * A live tail of the server's container log. Closing it stops the tail; the log pane
 * holds one at a time and closes it when the screen is hidden or the app exits.
 */
public final class ServerLogTailer implements AutoCloseable {

    private final Process logProcess;

    /**
     * @param logProcess the running {@code logs -f} process this handle closes
     */
    public ServerLogTailer(final Process logProcess) {
        this.logProcess = Objects.requireNonNull(logProcess, "logProcess");
    }

    @Override
    public void close() {
        logProcess.destroyForcibly();
        try {
            logProcess.waitFor(2, TimeUnit.SECONDS);
        } catch (final InterruptedException interruptedClose) {
            Thread.currentThread().interrupt();
        }
    }
}
