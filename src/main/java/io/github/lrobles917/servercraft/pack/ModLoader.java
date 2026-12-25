package io.github.lrobles917.servercraft.pack;

import java.util.Arrays;
import java.util.Optional;

/**
 * The mod loaders a server can run, and how the server image is told about each one: a
 * {@code TYPE} and a variable holding the loader's version. Forge, NeoForge and Fabric
 * were run in #38, Quilt in #40.
 */
public enum ModLoader {

    FORGE("Forge", "FORGE", "FORGE_VERSION", 1),
    NEOFORGE("NeoForge", "NEOFORGE", "NEOFORGE_VERSION", 6),
    FABRIC("Fabric", "FABRIC", "FABRIC_LOADER_VERSION", 4),
    QUILT("Quilt", "QUILT", "QUILT_LOADER_VERSION", 5);

    private final String displayName;
    private final String composeType;
    private final String composeVersionVariable;
    private final int curseForgeType;

    ModLoader(
            final String displayName, final String composeType, final String composeVersionVariable,
            final int curseForgeType) {
        this.displayName = displayName;
        this.composeType = composeType;
        this.composeVersionVariable = composeVersionVariable;
        this.curseForgeType = curseForgeType;
    }

    /**
     * @param curseForgeType the number CurseForge has for a loader, as in an instance's
     *                       {@code baseModLoader.type}
     * @return the loader, or empty for one ServerCraft can't run
     */
    public static Optional<ModLoader> findByCurseForgeType(final int curseForgeType) {
        return Arrays.stream(values()).filter(loader -> loader.curseForgeType == curseForgeType).findFirst();
    }

    /**
     * @param loaderId a loader and its version as a pack's manifest writes them, e.g.
     *                 "neoforge-21.1.268"
     * @return the loader, or empty for one ServerCraft can't run
     */
    public static Optional<ModLoader> findByManifestId(final String loaderId) {
        final String loaderName = loaderId.split("-", 2)[0];
        return Arrays.stream(values()).filter(loader -> loader.name().equalsIgnoreCase(loaderName)).findFirst();
    }

    /**
     * @return the loader's name as its own project writes it, e.g. "NeoForge"
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * @return the value for the container's {@code TYPE}
     */
    public String getComposeType() {
        return composeType;
    }

    /**
     * @return the container variable that holds the loader's version
     */
    public String getComposeVersionVariable() {
        return composeVersionVariable;
    }
}
