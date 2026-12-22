package io.github.lrobles917.servercraft.instance;

import java.util.List;

import io.github.lrobles917.servercraft.pack.ModReference;

/**
 * What the CurseForge instance says the server needs: the pack's own IDs, its versions,
 * and the mods added on top of the pack (each with its numeric project and file IDs —
 * slugs can never be resolved with this API key).
 *
 * @param packProjectId     the pack's CurseForge project ID
 * @param packFileId       the pack's CurseForge file ID
 * @param serverFilesFileId the pack team's official server-files zip, its file ID
 * @param packName         the pack's name from the manifest
 * @param packVersion      the pack's version from the manifest
 * @param minecraftVersion the Minecraft version the instance runs
 * @param forgeVersion     the Forge version the instance runs
 * @param addedMods        mods in the instance but not in the pack's manifest, by project ID
 */
public record InstanceInfo(
        int packProjectId,
        int packFileId,
        int serverFilesFileId,
        String packName,
        String packVersion,
        String minecraftVersion,
        String forgeVersion,
        List<ModReference> addedMods) {

    public InstanceInfo {
        addedMods = List.copyOf(addedMods);
    }
}
