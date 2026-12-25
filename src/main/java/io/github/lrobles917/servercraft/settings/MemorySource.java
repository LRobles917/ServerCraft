package io.github.lrobles917.servercraft.settings;

/**
 * Where the server's heap size came from, highest priority first. The window uses it to
 * decide what the RAM control may do (an environment variable or flag cannot be
 * overridden from the window) and whether "Use suggested" applies.
 */
public enum MemorySource {

    /**
     * The {@code --memory <n>G} flag of a headless start.
     */
    COMMAND_LINE,

    /**
     * The {@code SERVERCRAFT_MEMORY} environment variable.
     */
    ENVIRONMENT,

    /**
     * An amount the owner chose, saved in the server's settings.
     */
    SETTINGS,

    /**
     * Suggested from the free RAM right now.
     */
    SUGGESTED,

    /**
     * Free RAM could not be read, so the 8 GB default applies.
     */
    FALLBACK
}
