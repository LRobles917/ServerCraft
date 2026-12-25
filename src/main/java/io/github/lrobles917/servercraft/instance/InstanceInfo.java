package io.github.lrobles917.servercraft.instance;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

import io.github.lrobles917.servercraft.pack.ModLoader;
import io.github.lrobles917.servercraft.pack.ModReference;

/**
 * What a CurseForge instance says its server needs: the pack's own IDs, its versions and
 * loader, and the mods added on top of the pack (each with its numeric project and file
 * IDs — slugs can never be resolved with this API key).
 *
 * @param directory                  the instance's folder
 * @param packProjectId              the pack's CurseForge project ID; 0 for a profile the
 *                                   owner put together
 * @param packFileId                 the pack's CurseForge file ID; 0 for such a profile
 * @param serverFilesFileId          the pack author's official server-files zip, its file
 *                                   ID; empty when the author published none
 * @param packName                   the pack's name
 * @param packVersion                the pack's version; blank for a profile without one
 * @param minecraftVersion           the Minecraft version the instance runs
 * @param modLoader                  the mod loader the instance runs on
 * @param modLoaderVersion           the loader's version, e.g. "21.1.268"
 * @param recommendedMemoryMegabytes the RAM the pack's author recommends, when they say
 * @param hasVoiceChat               true when Simple Voice Chat is installed
 * @param addedMods                  enabled mods that aren't the pack's own, by project ID;
 *                                   resource packs and shaders are left out
 * @param installedMods              every enabled mod, the pack's own and the added ones
 */
public record InstanceInfo(
        Path directory,
        int packProjectId,
        int packFileId,
        OptionalInt serverFilesFileId,
        String packName,
        String packVersion,
        String minecraftVersion,
        ModLoader modLoader,
        String modLoaderVersion,
        OptionalInt recommendedMemoryMegabytes,
        boolean hasVoiceChat,
        List<ModReference> addedMods,
        List<InstalledMod> installedMods) {

    public InstanceInfo {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(serverFilesFileId, "serverFilesFileId");
        Objects.requireNonNull(packName, "packName");
        Objects.requireNonNull(packVersion, "packVersion");
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        Objects.requireNonNull(modLoader, "modLoader");
        Objects.requireNonNull(modLoaderVersion, "modLoaderVersion");
        Objects.requireNonNull(recommendedMemoryMegabytes, "recommendedMemoryMegabytes");
        addedMods = List.copyOf(addedMods);
        installedMods = List.copyOf(installedMods);
    }
}
