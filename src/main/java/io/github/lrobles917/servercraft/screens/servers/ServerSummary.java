package io.github.lrobles917.servercraft.screens.servers;

import java.util.Objects;
import java.util.Optional;

/**
 * One card on the servers screen.
 *
 * @param id         the server's folder name
 * @param name       what the owner calls it
 * @param isActive   true for the server Start starts
 * @param isRunning  true when it runs now
 * @param packLine   its pack, Minecraft version and loader; blank when it can't be read
 * @param memoryLine its RAM; blank when it can't be read
 * @param hasBuiltFiles true when ServerCraft built its server files, so they can be rebuilt
 * @param problem    why it can't be read, or empty
 */
public record ServerSummary(
        String id,
        String name,
        boolean isActive,
        boolean isRunning,
        String packLine,
        String memoryLine,
        boolean hasBuiltFiles,
        Optional<String> problem) {

    public ServerSummary {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(packLine, "packLine");
        Objects.requireNonNull(memoryLine, "memoryLine");
        Objects.requireNonNull(problem, "problem");
    }
}
