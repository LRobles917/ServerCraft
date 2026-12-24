package io.github.lrobles917.servercraft.update;

/**
 * Where an update stands once the installer has been handed to the system.
 */
public enum InstallOutcome {

    /** The new version is in place; it is used from the next time ServerCraft opens. */
    INSTALLED,

    /** Windows can't replace an open app: the installer waits until ServerCraft closes. */
    INSTALLS_AFTER_CLOSING
}
