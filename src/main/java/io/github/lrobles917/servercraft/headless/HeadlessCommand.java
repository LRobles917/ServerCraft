package io.github.lrobles917.servercraft.headless;

/**
 * A command the headless entry point can run, for starting the server on boot (#8) and
 * for driving it without a window.
 */
public enum HeadlessCommand {

    UP("up"),
    DOWN("down"),
    STATUS("status"),
    LOGS("logs"),
    BACKUP("backup"),
    PROFILES("profiles");

    private final String commandLineName;

    HeadlessCommand(final String commandLineName) {
        this.commandLineName = commandLineName;
    }

    /**
     * @return the word typed after {@code --headless}
     */
    public String getCommandLineName() {
        return commandLineName;
    }
}
