package io.github.lrobles917.servercraft.instance;

import java.nio.file.Path;
import java.util.Objects;

/**
 * One CurseForge instance on this PC, for the list to choose a pack from.
 *
 * @param directory the instance's folder
 * @param info      what it runs
 */
public record FoundInstance(Path directory, InstanceInfo info) {

    public FoundInstance {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(info, "info");
    }

    /**
     * @return its name in CurseForge, version, Minecraft version and loader, e.g. "Ambient
     *         Odyssey 1.8.1 · Minecraft 1.21.1 · NeoForge". The name is the folder's, since
     *         two instances can hold the same pack
     */
    public String describe() {
        return (directory.getFileName() + " " + info.packVersion()).trim()
                + " \u00b7 Minecraft " + info.minecraftVersion()
                + " \u00b7 " + info.modLoader().getDisplayName();
    }
}
