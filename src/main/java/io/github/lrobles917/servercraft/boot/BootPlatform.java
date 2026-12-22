package io.github.lrobles917.servercraft.boot;

import java.util.Locale;

/**
 * The ways a desktop OS starts a program on its own. Each one differs in where the entry
 * lives and in when it runs.
 */
public enum BootPlatform {

    /** A systemd user service. With linger on it runs at boot, before anyone logs in. */
    LINUX,

    /** A launchd LaunchAgent, which runs when the user logs in. */
    MAC,

    /** A script in the user's Startup folder, which runs when the user logs in. */
    WINDOWS;

    /**
     * @param operatingSystemName {@code System.getProperty("os.name")}: "Linux", "Mac OS X",
     *                            "Windows 11", ...
     * @return the matching platform; anything not Windows or macOS counts as Linux, as in
     *         {@code AppPathsService}
     */
    public static BootPlatform fromOperatingSystemName(final String operatingSystemName) {
        final String operatingSystem = operatingSystemName.toLowerCase(Locale.ROOT);
        if (operatingSystem.contains("win")) {
            return WINDOWS;
        }
        if (operatingSystem.contains("mac") || operatingSystem.contains("darwin")) {
            return MAC;
        }
        return LINUX;
    }

    /**
     * @return what the switch says: Linux starts at boot (linger), the others at login
     */
    public String getSwitchLabel() {
        return this == LINUX ? "Start when this PC boots" : "Start when I log in";
    }
}
