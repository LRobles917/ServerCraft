package io.github.lrobles917.servercraft.settings;

import java.util.Optional;

/**
 * The world type the server generates when the world is first created. It cannot be
 * changed afterwards without deleting the world — a later change is warned about, not
 * applied to an existing world.
 */
public enum WorldType {

    /**
     * The pack's skyblock-style world type. Chosen for the real server (verified in the
     * spike, #1).
     */
    SKY_VAULTS("sky_vaults", "the_vault:sky_vaults"),

    /**
     * The standard overworld.
     */
    NORMAL("normal", "default");

    private final String settingsName;
    private final String composeLevelType;

    WorldType(final String settingsName, final String composeLevelType) {
        this.settingsName = settingsName;
        this.composeLevelType = composeLevelType;
    }

    /**
     * @return the word stored in server.json
     */
    public String getSettingsName() {
        return settingsName;
    }

    /**
     * @return the value for the container's {@code LEVEL_TYPE}
     */
    public String getComposeLevelType() {
        return composeLevelType;
    }

    /**
     * @param settingsName the word from server.json
     * @return the world type, or empty if the word names none
     */
    public static Optional<WorldType> parse(final String settingsName) {
        return switch (settingsName) {
            case "sky_vaults" -> Optional.of(SKY_VAULTS);
            case "normal" -> Optional.of(NORMAL);
            default -> Optional.empty();
        };
    }
}
