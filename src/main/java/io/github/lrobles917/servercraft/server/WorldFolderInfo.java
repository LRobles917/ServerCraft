package io.github.lrobles917.servercraft.server;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * What a server's folder holds.
 *
 * @param sizeBytes  how much its files add up to; 0 when it has none yet
 * @param lastRunAt  when the server last wrote its log; empty when it never ran
 */
public record WorldFolderInfo(long sizeBytes, Optional<Instant> lastRunAt) {

    public WorldFolderInfo {
        Objects.requireNonNull(lastRunAt, "lastRunAt");
    }
}
