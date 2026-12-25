package io.github.lrobles917.servercraft.pack;

/**
 * Why a mod is suggested for a side (#43), from the least to the most certain. The review
 * list shows them in this order, so the ones worth a look come first.
 */
public enum SideReason {

    NOTHING_KNOWN("Nothing says where it belongs, so it goes on the server", true),
    CLIENT_TAG("CurseForge lists it for players only, which is often wrong", true),
    IMAGE_LIST("Known as a mod for players only", false),
    JAR("The mod itself says so", false),
    CURSEFORGE_TAGS("CurseForge lists it for servers too", false),
    BUILT_IN_LIST("Checked by ServerCraft", false),
    OWNER("You chose this before", false);

    private final String description;
    private final boolean isUncertain;

    SideReason(final String description, final boolean isUncertain) {
        this.description = description;
        this.isUncertain = isUncertain;
    }

    /**
     * @return the reason in a few words, for the owner
     */
    public String getDescription() {
        return description;
    }

    /**
     * @return true when the suggestion may well be wrong
     */
    public boolean isUncertain() {
        return isUncertain;
    }
}
