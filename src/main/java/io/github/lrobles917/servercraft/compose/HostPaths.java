package io.github.lrobles917.servercraft.compose;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Where the generated server's files live on this machine, taken from
 * {@code AppPathsService} and injected so the writer stays testable.
 *
 * @param serverDataDirectory  where {@code compose.yaml}, {@code .env}, {@code data/}
 *                             and {@code backups/} live
 * @param serverCacheDirectory where downloads live, e.g. the cached server-files zip
 */
public record HostPaths(Path serverDataDirectory, Path serverCacheDirectory) {

    public HostPaths {
        Objects.requireNonNull(serverDataDirectory, "serverDataDirectory");
        Objects.requireNonNull(serverCacheDirectory, "serverCacheDirectory");
    }

    /**
     * @return the directory the container mounts as {@code /data}: the server's world
     */
    public Path getServerWorldDirectory() {
        return serverDataDirectory.resolve("data");
    }
}
