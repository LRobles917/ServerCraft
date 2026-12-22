package io.github.lrobles917.servercraft.server;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.Sleeper;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Waits for a freshly started server to answer its console, so work that needs the
 * console runs without a window watching the status. A headless Start (including the
 * one at boot) needs this to sync the whitelist and operators. The modded server takes a
 * minute or more to load. The wait asks {@code list} every few seconds and gives up
 * after a limit. It also gives up early when the container is seen stopped twice in a
 * row, which a single restart blip does not cause.
 */
public final class ConsoleReadinessService implements Service {

    /** How often the console is asked while the server loads. */
    public static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(5);

    /** How long a start may take before the wait gives up. */
    public static final Duration DEFAULT_WAIT_LIMIT = Duration.ofMinutes(10);

    private static final int STOPPED_CHECKS_BEFORE_GIVING_UP = 2;

    private final Supplier<OperationResult<Boolean>> containerRunningCheck;
    private final Function<String, OperationResult<String>> consoleCommandSender;
    private final Sleeper sleeper;
    private final Duration pollInterval;
    private final Duration waitLimit;

    /**
     * @param containerRunningCheck says whether the server container runs, normally
     *                              {@code ContainerCommandService::isContainerRunning}
     * @param consoleCommandSender  sends one console command, normally
     *                              {@code ContainerCommandService::sendConsoleCommand}
     * @param sleeper               pauses between checks
     * @param pollInterval          the pause between checks
     * @param waitLimit             how long to wait in total before giving up
     */
    public ConsoleReadinessService(
            final Supplier<OperationResult<Boolean>> containerRunningCheck,
            final Function<String, OperationResult<String>> consoleCommandSender,
            final Sleeper sleeper,
            final Duration pollInterval,
            final Duration waitLimit) {
        this.containerRunningCheck = Objects.requireNonNull(containerRunningCheck, "containerRunningCheck");
        this.consoleCommandSender = Objects.requireNonNull(consoleCommandSender, "consoleCommandSender");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
        this.pollInterval = Objects.requireNonNull(pollInterval, "pollInterval");
        this.waitLimit = Objects.requireNonNull(waitLimit, "waitLimit");
        if (pollInterval.isNegative() || pollInterval.isZero()) {
            throw new IllegalArgumentException("pollInterval must be positive: " + pollInterval);
        }
    }

    /**
     * Blocks until the server answers its console, the container stops, or the limit
     * passes. Call it off the UI thread.
     *
     * @return about how long the wait took, or a readable error saying why it gave up;
     *         never throws
     */
    public OperationResult<Duration> waitForConsole() {
        Duration waitedSoFar = Duration.ZERO;
        int stoppedChecksInARow = 0;
        while (true) {
            final OperationResult<Boolean> runningResult = containerRunningCheck.get();
            // A runtime that does not answer is not proof the server stopped: keep waiting.
            final boolean isSeenStopped = runningResult.isSuccess() && !runningResult.getValue();
            stoppedChecksInARow = isSeenStopped ? stoppedChecksInARow + 1 : 0;
            if (stoppedChecksInARow >= STOPPED_CHECKS_BEFORE_GIVING_UP) {
                return OperationResult.failure(new UserFacingError(
                        "The server stopped while starting",
                        "The server's container stopped before its console answered, so the whitelist"
                                + " and operators were not synced.",
                        "container seen stopped " + stoppedChecksInARow + " times in a row after "
                                + waitedSoFar.toSeconds() + " s",
                        "Look at the server log (servercraft --headless logs) for the reason, then start"
                                + " it again."));
            }
            if (!isSeenStopped && consoleCommandSender.apply("list").isSuccess()) {
                return OperationResult.success(waitedSoFar);
            }
            if (waitedSoFar.compareTo(waitLimit) >= 0) {
                return OperationResult.failure(new UserFacingError(
                        "The server did not answer in time",
                        "The server's console did not answer within " + waitLimit.toMinutes()
                                + " minutes, so the whitelist and operators were not synced.",
                        "waited " + waitedSoFar.toSeconds() + " s",
                        "The server may still be loading. Open ServerCraft once it runs: the window"
                                + " syncs the lists as soon as the console answers."));
            }
            try {
                sleeper.sleep(pollInterval);
            } catch (final InterruptedException interruptedWait) {
                Thread.currentThread().interrupt();
                return OperationResult.failure(new UserFacingError(
                        "Waiting for the server was cancelled",
                        "ServerCraft stopped waiting for the server's console, so the whitelist and"
                                + " operators were not synced.",
                        interruptedWait.toString(),
                        "Open ServerCraft once the server runs: the window syncs the lists then."));
            }
            waitedSoFar = waitedSoFar.plus(pollInterval);
        }
    }
}
