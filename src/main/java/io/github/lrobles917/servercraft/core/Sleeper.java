package io.github.lrobles917.servercraft.core;

import java.time.Duration;

/**
 * Pauses the calling thread; injectable so code that waits (for a server to come up,
 * for a retry) is tested without real time passing.
 */
@FunctionalInterface
public interface Sleeper {

    /**
     * @param pauseLength how long to pause
     * @throws InterruptedException when the thread is interrupted while paused
     */
    void sleep(Duration pauseLength) throws InterruptedException;

    /**
     * @return a sleeper that really pauses, with {@link Thread#sleep(Duration)}
     */
    static Sleeper createThreadSleeper() {
        return Thread::sleep;
    }
}
