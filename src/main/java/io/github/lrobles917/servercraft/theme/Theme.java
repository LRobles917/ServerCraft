package io.github.lrobles917.servercraft.theme;

import java.util.Optional;

/**
 * The window's colour theme. Light is the default; dark is the owner's choice from the
 * moon/sun button in each screen's header.
 */
public enum Theme {

    /**
     * Dark text on light surfaces. The default.
     */
    LIGHT("light"),

    /**
     * Light text on dark surfaces.
     */
    DARK("dark");

    private final String settingsName;

    Theme(final String settingsName) {
        this.settingsName = settingsName;
    }

    /**
     * @return the word stored in the launcher's preference file
     */
    public String getSettingsName() {
        return settingsName;
    }

    /**
     * @return the other theme, which the toggle button switches to
     */
    public Theme getOppositeTheme() {
        return this == LIGHT ? DARK : LIGHT;
    }

    /**
     * @param settingsName the word from the preference file
     * @return the theme, or empty if the word names none
     */
    public static Optional<Theme> parse(final String settingsName) {
        return switch (settingsName) {
            case "light" -> Optional.of(LIGHT);
            case "dark" -> Optional.of(DARK);
            default -> Optional.empty();
        };
    }
}
