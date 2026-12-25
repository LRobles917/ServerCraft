package io.github.lrobles917.servercraft.settings;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The world type the server generates when the world is first created. It cannot be
 * changed afterwards without deleting the world — a later change is warned about, not
 * applied to an existing world.
 *
 * <p>Every Minecraft server has the types in {@link #getCommonTypes()}. A pack can add its
 * own, such as Vault Hunters' Sky Vaults, and any other mod's type can be named by its ID.
 *
 * @param settingsName the word stored in the settings
 * @param levelType    the value for the container's {@code LEVEL_TYPE} from Minecraft 1.19 on
 * @param oldLevelType the value for older versions, which is often the same
 * @param displayName  the name shown in the setup screen
 * @param description  a few words about it, shown under the name
 */
public record WorldType(
        String settingsName, String levelType, String oldLevelType, String displayName, String description) {

    /**
     * Vault Hunters' skyblock-style world type. Chosen for the real server (verified in the
     * spike, #1).
     */
    public static final WorldType SKY_VAULTS = new WorldType(
            "sky_vaults", "the_vault:sky_vaults", "the_vault:sky_vaults", "Sky Vaults", "The pack's skyblock world");

    /**
     * Whatever the pack's own server.properties says (#41). The container isn't told a type,
     * so without one in the pack the world is a normal one.
     */
    public static final WorldType FROM_PACK = new WorldType(
            "pack", "", "", "The pack's own", "What the pack's author chose");

    /**
     * The standard overworld.
     */
    public static final WorldType NORMAL = new WorldType(
            "normal", "minecraft:normal", "default", "Normal world", "Standard overworld");

    /**
     * A flat world.
     */
    public static final WorldType FLAT = new WorldType(
            "flat", "flat", "flat", "Flat", "No hills, caves or oceans");

    /**
     * The standard overworld with much larger biomes.
     */
    public static final WorldType LARGE_BIOMES = new WorldType(
            "large_biomes", "minecraft:large_biomes", "largeBiomes", "Large biomes", "Each biome is much larger");

    /**
     * The standard overworld with extreme mountains.
     */
    public static final WorldType AMPLIFIED = new WorldType(
            "amplified", "amplified", "amplified", "Amplified", "Extreme mountains; needs a faster PC");

    /** A mod's world type ID, such as {@code the_vault:sky_vaults}. */
    private static final Pattern TYPE_ID_PATTERN = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private static final int FIRST_MINOR_VERSION_WITH_TYPE_IDS = 19;
    private static final Pattern MINECRAFT_1_VERSION_PATTERN = Pattern.compile("1\\.(\\d{1,4})(?:\\D.*)?");

    public WorldType {
        Objects.requireNonNull(settingsName, "settingsName");
        Objects.requireNonNull(levelType, "levelType");
        Objects.requireNonNull(oldLevelType, "oldLevelType");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(description, "description");
    }

    /**
     * @return the types every Minecraft server has, the usual one first
     */
    public static List<WorldType> getCommonTypes() {
        return List.of(NORMAL, FLAT, LARGE_BIOMES, AMPLIFIED);
    }

    /**
     * Minecraft 1.19 renamed some types. With a name it doesn't know the server starts
     * anyway, logs a warning and makes a normal world, so the name has to match the version.
     *
     * @param minecraftVersion the version the server runs, e.g. "1.18.2"
     * @return the value for the container's {@code LEVEL_TYPE} on that version; blank for
     *         {@link #FROM_PACK}, which leaves it out
     */
    public String getLevelTypeFor(final String minecraftVersion) {
        final Matcher versionMatcher = MINECRAFT_1_VERSION_PATTERN.matcher(minecraftVersion);
        final boolean isOldVersion = versionMatcher.matches()
                && Integer.parseInt(versionMatcher.group(1)) < FIRST_MINOR_VERSION_WITH_TYPE_IDS;
        return isOldVersion ? oldLevelType : levelType;
    }

    /**
     * @param settingsName the word from the settings, or a world type ID the owner typed
     * @return the world type, or empty if the text is neither a known word nor an ID like
     *         {@code mod:type}
     */
    public static Optional<WorldType> parse(final String settingsName) {
        return Stream.concat(Stream.of(SKY_VAULTS, FROM_PACK), getCommonTypes().stream())
                .filter(knownType -> knownType.settingsName().equals(settingsName))
                .findFirst()
                .or(() -> TYPE_ID_PATTERN.matcher(settingsName).matches()
                        ? Optional.of(new WorldType(
                                settingsName, settingsName, settingsName, settingsName, "Typed by you"))
                        : Optional.empty());
    }
}
