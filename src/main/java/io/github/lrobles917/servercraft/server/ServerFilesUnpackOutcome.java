package io.github.lrobles917.servercraft.server;

/**
 * What {@link ServerFilesUnpackService} did with the pack's server files before a Start.
 */
public enum ServerFilesUnpackOutcome {

    /** This pack version was already in the data folder; nothing was touched. */
    ALREADY_UNPACKED,

    /** The files were just unpacked, so the container has nothing left to unpack. */
    UNPACKED,

    /**
     * ServerCraft may not write there, so the container unpacks the files itself. Normal
     * under rootless Podman, where the data folder belongs to the container's user after
     * the first start; it takes seconds on Linux.
     */
    LEFT_TO_CONTAINER
}
