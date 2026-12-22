package io.github.lrobles917.servercraft.pack;

import java.util.List;

/**
 * Everything needed to build the server for one version of the pack. This is the
 * built-in pack profile's shape: the pack's own IDs, plus the mods added on top of the
 * pack that must be on both sides of the connection.
 *
 * @param packProjectId    the pack's CurseForge project ID
 * @param packFileId      the pack's CurseForge file ID (the client pack file)
 * @param serverFilesFileId the pack team's official server-files zip, its CurseForge file ID
 * @param packName        the pack's name, e.g. "Vault Hunters Third Edition Remastered"
 * @param packVersion     the pack's version, e.g. "4.0.3"
 * @param minecraftVersion the Minecraft version the pack runs
 * @param forgeVersion    the Forge version the pack runs
 * @param bothSidesMods   mods that must be on the server and every client
 */
public record PackProfile(
        int packProjectId,
        int packFileId,
        int serverFilesFileId,
        String packName,
        String packVersion,
        String minecraftVersion,
        String forgeVersion,
        List<ModReference> bothSidesMods) {

    public PackProfile {
        bothSidesMods = List.copyOf(bothSidesMods);
    }
}
