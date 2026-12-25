package io.github.lrobles917.servercraft.pack;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * The server-files zip the container unpacks: the pack author's official one on CurseForge,
 * or one ServerCraft builds from the instance when the author publishes none (#43).
 *
 * @param fileId    the zip's CurseForge file ID; 0 for one built on this PC
 * @param sha1      the SHA-1 CurseForge records for it when ServerCraft knows it, so a
 *                  cached download can be verified without a network round trip
 * @param sizeBytes the zip's size when ServerCraft knows it, to say how big the download is
 */
public record ServerFiles(int fileId, Optional<String> sha1, OptionalLong sizeBytes) {

    /** How the owner gets back a zip that only exists on this PC. */
    public static final String REBUILD_HINT =
            "Choose Switch server, All servers, then More, Rebuild from your instance.";

    private static final int BUILT_HERE_FILE_ID = 0;

    public ServerFiles {
        Objects.requireNonNull(sha1, "sha1");
        Objects.requireNonNull(sizeBytes, "sizeBytes");
    }

    /**
     * @return server files still to be built from the instance
     */
    public static ServerFiles createUnbuilt() {
        return createFromFileId(BUILT_HERE_FILE_ID);
    }

    /**
     * @param sha1      the SHA-1 of the zip ServerCraft built, which also names its folder
     * @param sizeBytes its size
     * @return the server files built on this PC
     */
    public static ServerFiles createBuilt(final String sha1, final long sizeBytes) {
        return new ServerFiles(BUILT_HERE_FILE_ID, Optional.of(sha1), OptionalLong.of(sizeBytes));
    }

    /**
     * @return true when the zip comes from this PC and can't be downloaded
     */
    public boolean isBuiltHere() {
        return fileId == BUILT_HERE_FILE_ID;
    }

    /**
     * @return true when ServerCraft still has to build the zip
     */
    public boolean isUnbuilt() {
        return isBuiltHere() && sha1.isEmpty();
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
