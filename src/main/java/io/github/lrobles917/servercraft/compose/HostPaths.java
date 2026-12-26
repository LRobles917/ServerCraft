package io.github.lrobles917.servercraft.compose;

import java.nio.file.Path;
import java.util.Objects;

import io.github.lrobles917.servercraft.pack.ServerFiles;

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

    /** Under the data folder: a folder per zip ServerCraft built, named after its SHA-1. */
    public static final String BUILT_SERVER_FILES_FOLDER = "built-server-files";

    /** What every server-files zip is called on this PC. */
    public static final String SERVER_FILES_ZIP_NAME = "server-files.zip";

    public HostPaths {
        Objects.requireNonNull(serverDataDirectory, "serverDataDirectory");
        Objects.requireNonNull(serverCacheDirectory, "serverCacheDirectory");
        Objects.requireNonNull(serverWorldDirectory, "serverWorldDirectory");
    }

    /**
     * Downloads can be fetched again, so they are in the cache. A zip built here can't, so
     * it is with the servers.
     *
     * @param serverFiles a pack's server files, downloaded or built
     * @return where that zip is, or will be, on this PC
     */
    public Path getServerFilesZip(final ServerFiles serverFiles) {
        final Path zipFolder = serverFiles.isBuiltHere()
                ? serverDataDirectory.resolve(BUILT_SERVER_FILES_FOLDER).resolve(serverFiles.sha1().orElse("not-built"))
                : serverCacheDirectory.resolve("downloads").resolve(String.valueOf(serverFiles.fileId()));
        return zipFolder.resolve(SERVER_FILES_ZIP_NAME);
    }

    /**
     * @return the owner-only file holding the playit.gg agent's secret key; the tunnel
     *         agent runs only when it exists
     */
    public Path getPlayitSecretKeyFile() {
        return serverDataDirectory.resolve(PlayitKeyFileService.KEY_FILE_NAME);
    }
}
