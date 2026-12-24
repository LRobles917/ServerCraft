package io.github.lrobles917.servercraft.update;

import java.io.IOException;

/**
 * Starts a process that outlives ServerCraft; injected so tests start nothing.
 */
@FunctionalInterface
public interface ProcessStarter {

    /**
     * @param processBuilder the process, ready to start
     * @return the running process
     * @throws IOException when it can't be started
     */
    Process startProcess(ProcessBuilder processBuilder) throws IOException;
}
