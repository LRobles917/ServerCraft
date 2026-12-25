package io.github.lrobles917.servercraft.pack;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.settings.MemoryGuidance;
import io.github.lrobles917.servercraft.settings.WorldType;

/**
 * Everything needed to build the server for one version of a pack: its IDs and versions,
 * the mods added on top of it that must be on both sides of the connection, and what is
 * particular to the pack (its own world types, how much RAM it wants, voice chat).
 *
 * @param packProjectId    the pack's CurseForge project ID
 * @param packFileId       the pack's CurseForge file ID (the client pack file)
 * @param serverFiles      the pack author's official server files, or the ones built here
 * @param packName         the pack's name, e.g. "Vault Hunters Third Edition Remastered"
 * @param packVersion      the pack's version, e.g. "4.0.3"
 * @param minecraftVersion the Minecraft version the pack runs
 * @param modLoader        the mod loader the pack runs on
 * @param modLoaderVersion the loader's version, without the loader's name, e.g. "40.3.11"
 * @param javaVersion      the Java version Minecraft needs, e.g. 17; it picks the server image
 * @param bothSidesMods    mods that must be on the server and every client
 * @param ownWorldTypes    world types the pack itself adds, the recommended one first;
 *                         empty for most packs
 * @param memoryGuidance   how much RAM to suggest and when to warn
 * @param hasVoiceChat     true when the pack includes Simple Voice Chat, which needs its
 *                         own UDP port
 */
public record PackDefinition(
        int packProjectId,
        int packFileId,
        ServerFiles serverFiles,
        String packName,
        String packVersion,
        String minecraftVersion,
        ModLoader modLoader,
        String modLoaderVersion,
        int javaVersion,
        List<ModReference> bothSidesMods,
        List<WorldType> ownWorldTypes,
        MemoryGuidance memoryGuidance,
        boolean hasVoiceChat) {

    public PackDefinition {
        Objects.requireNonNull(serverFiles, "serverFiles");
        Objects.requireNonNull(packName, "packName");
        Objects.requireNonNull(packVersion, "packVersion");
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        Objects.requireNonNull(modLoader, "modLoader");
        Objects.requireNonNull(modLoaderVersion, "modLoaderVersion");
        bothSidesMods = List.copyOf(bothSidesMods);
        ownWorldTypes = List.copyOf(ownWorldTypes);
        Objects.requireNonNull(memoryGuidance, "memoryGuidance");
    }

    /**
     * @param newServerFiles the zip to run instead
     * @return the same pack with those server files
     */
    public PackDefinition withServerFiles(final ServerFiles newServerFiles) {
        return new PackDefinition(packProjectId, packFileId, newServerFiles, packName, packVersion, minecraftVersion,
                modLoader, modLoaderVersion, javaVersion, bothSidesMods, ownWorldTypes, memoryGuidance, hasVoiceChat);
    }

    /**
     * @param newBothSidesMods the mods players add to the pack themselves
     * @return the same pack with those mods
     */
    public PackDefinition withBothSidesMods(final List<ModReference> newBothSidesMods) {
        return new PackDefinition(packProjectId, packFileId, serverFiles, packName, packVersion, minecraftVersion,
                modLoader, modLoaderVersion, javaVersion, newBothSidesMods, ownWorldTypes, memoryGuidance,
                hasVoiceChat);
    }

    /**
     * @return true for a profile the owner put together, which isn't on CurseForge
     */
    public boolean isOwnProfile() {
        return packProjectId == 0;
    }

    /**
     * Profiles the owner put together all have the project ID 0, so those are told apart by
     * their name.
     *
     * @param otherPack another pack
     * @return true when both are the same pack, in any version
     */
    public boolean isSamePackAs(final PackDefinition otherPack) {
        return packProjectId == otherPack.packProjectId()
                && (!isOwnProfile() || packName.equals(otherPack.packName()));
    }

    /**
     * @param otherPack another pack
     * @return true when a world made with one can be opened with the other: the same version
     *         of the same pack, or an own profile on the same Minecraft version and loader
     */
    public boolean canShareWorldWith(final PackDefinition otherPack) {
        return isSamePackAs(otherPack)
                && packFileId == otherPack.packFileId()
                && minecraftVersion.equals(otherPack.minecraftVersion())
                && modLoader == otherPack.modLoader();
    }

    /**
     * @return its name and version, e.g. "Ambient Odyssey 1.8.1"
     */
    public String getDisplayName() {
        return (packName + " " + packVersion).trim();
    }

    /**
     * @return the world types to choose from, the suggested one first: the pack's own when
     *         ServerCraft knows them, otherwise whatever the pack's server.properties says;
     *         then the ones every Minecraft server has
     */
    public List<WorldType> getOfferedWorldTypes() {
        final List<WorldType> packWorldTypes = ownWorldTypes.isEmpty() ? List.of(WorldType.FROM_PACK) : ownWorldTypes;
        return Stream.concat(packWorldTypes.stream(), WorldType.getCommonTypes().stream()).toList();
    }
}
