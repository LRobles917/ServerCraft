package io.github.lrobles917.servercraft.compose;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Where the generated server's files live on this machine, taken from
 * {@code AppPathsService} and injected so the writer stays testable.
 *
 * @param serverDataDirectory  where {@code compose.yaml}, {@code .env}, the playit.gg key
 *                             and {@code backups/} live, shared by every saved server
 * @param serverCacheDirectory where downloads live, e.g. the cached server-files zip
 * @param serverWorldDirectory the directory the container mounts as {@code /data}: this
 *                             server's own world, mods and configs (#39)
 */
public record HostPaths(Path serverDataDirectory, Path serverCacheDirectory, Path serverWorldDirectory) {

    public HostPaths {
        Objects.requireNonNull(serverDataDirectory, "serverDataDirectory");
        Objects.requireNonNull(serverCacheDirectory, "serverCacheDirectory");
        Objects.requireNonNull(serverWorldDirectory, "serverWorldDirectory");
    }

    /**
     * @return the owner-only file holding the playit.gg agent's secret key; the tunnel
     *         agent runs only when it exists
     */
    public Path getPlayitSecretKeyFile() {
        return serverDataDirectory.resolve(PlayitKeyFileService.KEY_FILE_NAME);
    }
}
