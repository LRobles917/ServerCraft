package io.github.lrobles917.servercraft.pack;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * The pack author's official server-files zip on CurseForge, which the container unpacks.
 *
 * @param fileId    the zip's CurseForge file ID
 * @param sha1      the SHA-1 CurseForge records for it when ServerCraft knows it, so a
 *                  cached download can be verified without a network round trip
 * @param sizeBytes the zip's size when ServerCraft knows it, to say how big the download is
 */
public record ServerFiles(int fileId, Optional<String> sha1, OptionalLong sizeBytes) {

    public ServerFiles {
        Objects.requireNonNull(sha1, "sha1");
        Objects.requireNonNull(sizeBytes, "sizeBytes");
    }

    /**
     * @param fileId the zip's CurseForge file ID
     * @return server files ServerCraft knows only the ID of; CurseForge is asked for the
     *         rest when they are downloaded
     */
    public static ServerFiles createFromFileId(final int fileId) {
        return new ServerFiles(fileId, Optional.empty(), OptionalLong.empty());
    }
}
