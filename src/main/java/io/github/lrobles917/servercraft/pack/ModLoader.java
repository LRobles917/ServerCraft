package io.github.lrobles917.servercraft.pack;

/**
 * The mod loaders a server can run, and how the server image is told about each one: a
 * {@code TYPE} and a variable holding the loader's version. Forge, NeoForge and Fabric
 * were run in #38; Quilt's names come from the image's documentation.
 */
public enum ModLoader {

    FORGE("Forge", "FORGE", "FORGE_VERSION"),
    NEOFORGE("NeoForge", "NEOFORGE", "NEOFORGE_VERSION"),
    FABRIC("Fabric", "FABRIC", "FABRIC_LOADER_VERSION"),
    QUILT("Quilt", "QUILT", "QUILT_LOADER_VERSION");

    private final String displayName;
    private final String composeType;
    private final String composeVersionVariable;

    ModLoader(final String displayName, final String composeType, final String composeVersionVariable) {
        this.displayName = displayName;
        this.composeType = composeType;
        this.composeVersionVariable = composeVersionVariable;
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
