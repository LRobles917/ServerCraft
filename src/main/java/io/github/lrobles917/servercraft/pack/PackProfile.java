package io.github.lrobles917.servercraft.pack;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything needed to build the server for one version of the pack: the pack's own
 * IDs, plus the mods added on top of the pack that must be on both sides of the
 * connection.
 *
 * @param packProjectId     the pack's CurseForge project ID
 * @param packFileId        the pack's CurseForge file ID (the client pack file)
 * @param serverFilesFileId the pack team's official server-files zip, its file ID
 * @param serverFilesSha1   the SHA-1 CurseForge records for that zip when ServerCraft
 *                          knows it, so a cached download can be verified without a
 *                          network round trip
 * @param packName          the pack's name, e.g. "Vault Hunters Third Edition Remastered"
 * @param packVersion       the pack's version, e.g. "4.0.3"
 * @param minecraftVersion  the Minecraft version the pack runs
 * @param forgeVersion      the Forge version the pack runs
 * @param bothSidesMods     mods that must be on the server and every client
 */
public record PackProfile(
        int packProjectId,
        int packFileId,
        int serverFilesFileId,
        Optional<String> serverFilesSha1,
        String packName,
        String packVersion,
        String minecraftVersion,
        String forgeVersion,
        List<ModReference> bothSidesMods) {

    public PackProfile {
        serverFilesSha1 = Objects.requireNonNull(serverFilesSha1, "serverFilesSha1");
        bothSidesMods = List.copyOf(bothSidesMods);
    }
}
