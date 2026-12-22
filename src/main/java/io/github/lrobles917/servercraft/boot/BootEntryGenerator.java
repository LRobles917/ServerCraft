package io.github.lrobles917.servercraft.boot;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Writes the text of the entry each OS uses to start the server on its own. Each entry
 * runs {@code <launcher> --headless up}: a systemd user unit on Linux, a LaunchAgent
 * plist on macOS, a script in the Startup folder on Windows. Pure text, no I/O, so every
 * platform's entry is tested on any machine. A failed start (the container runtime or
 * the network not ready yet) is retried every minute, up to 10 times.
 */
public final class BootEntryGenerator {

    /** The systemd user unit's file name. */
    public static final String SYSTEMD_UNIT_NAME = "servercraft.service";

    /** The LaunchAgent's label, which is also its file name without {@code .plist}. */
    public static final String LAUNCH_AGENT_LABEL = "io.github.lrobles917.servercraft";

    /** The Windows Startup folder script's file name. */
    public static final String WINDOWS_STARTUP_SCRIPT_NAME = "ServerCraft.cmd";

    /**
     * The comment line in the unit that records whether ServerCraft turned linger on, so
     * turning the switch off can leave linger as it found it.
     */
    public static final String LINGER_MARKER = "# ServerCraft turned on linger: ";

    private static final int MAXIMUM_START_ATTEMPTS = 10;
    private static final int SECONDS_BETWEEN_ATTEMPTS = 60;

    /**
     * @param launcherPath      the absolute path of {@code servercraft.sh} (or the packaged
     *                          app's binary)
     * @param searchPath        the {@code PATH} to run with, so {@code java} and
     *                          {@code podman} are found as they are in a terminal; blank
     *                          keeps systemd's own
     * @param hasTurnedOnLinger whether ServerCraft turns linger on along with this unit
     * @return the unit file's text
     */
    public String generateSystemdUnit(
            final Path launcherPath, final String searchPath, final boolean hasTurnedOnLinger) {
        Objects.requireNonNull(launcherPath, "launcherPath");
        Objects.requireNonNull(searchPath, "searchPath");
        final String quotedLauncher = quoteSystemdArgument(launcherPath.toString());
        final StringBuilder unit = new StringBuilder();
        unit.append("# Written by ServerCraft: starts the Minecraft server and its playit.gg tunnel\n");
        unit.append("# when this PC boots, before anyone logs in. Turn it off with the \"Start when\n");
        unit.append("# this PC boots\" switch in ServerCraft's server screen rather than editing this.\n");
        unit.append(LINGER_MARKER).append(hasTurnedOnLinger ? "yes" : "no").append('\n');
        unit.append("[Unit]\n");
        unit.append("Description=ServerCraft Minecraft server and playit.gg tunnel\n");
        unit.append("# A start that fails (network or container runtime not ready yet) is retried\n");
        unit.append("# every minute, at most ").append(MAXIMUM_START_ATTEMPTS).append(" times an hour.\n");
        unit.append("StartLimitIntervalSec=1h\n");
        unit.append("StartLimitBurst=").append(MAXIMUM_START_ATTEMPTS).append('\n');
        unit.append('\n');
        unit.append("[Service]\n");
        unit.append("Type=oneshot\n");
        unit.append("RemainAfterExit=yes\n");
        if (!searchPath.isBlank()) {
            unit.append("Environment=").append(quoteSystemdEnvironment("PATH=" + searchPath)).append('\n');
        }
        unit.append("ExecStart=").append(quotedLauncher).append(" --headless up\n");
        unit.append("ExecStop=").append(quotedLauncher).append(" --headless down\n");
        unit.append("Restart=on-failure\n");
        unit.append("RestartSec=").append(SECONDS_BETWEEN_ATTEMPTS).append("s\n");
        unit.append("# up waits for the console (up to 10 minutes) to sync the whitelist.\n");
        unit.append("TimeoutStartSec=20min\n");
        unit.append("# down saves the world; the server gets 2 minutes to stop.\n");
        unit.append("TimeoutStopSec=5min\n");
        unit.append('\n');
        unit.append("[Install]\n");
        unit.append("WantedBy=default.target\n");
        return unit.toString();
    }

    /**
     * @param launcherPath the absolute path of the launcher
     * @param searchPath   the {@code PATH} to run with; launchd's own lacks Homebrew and
     *                     Docker Desktop. Blank leaves it out
     * @param logFile      where the start's output goes
     * @return the LaunchAgent plist's text
     */
    public String generateLaunchAgentPlist(
            final Path launcherPath, final String searchPath, final Path logFile) {
        Objects.requireNonNull(launcherPath, "launcherPath");
        Objects.requireNonNull(searchPath, "searchPath");
        Objects.requireNonNull(logFile, "logFile");
        final StringBuilder plist = new StringBuilder();
        plist.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        plist.append("<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\""
                + " \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n");
        plist.append("<!-- Written by ServerCraft: starts the Minecraft server and its playit.gg tunnel\n");
        plist.append("     when you log in. Turn it off with the \"Start when I log in\" switch. -->\n");
        plist.append("<plist version=\"1.0\">\n");
        plist.append("<dict>\n");
        plist.append("    <key>Label</key>\n");
        plist.append("    <string>").append(LAUNCH_AGENT_LABEL).append("</string>\n");
        plist.append("    <key>ProgramArguments</key>\n");
        plist.append("    <array>\n");
        plist.append("        <string>").append(escapeXml(launcherPath.toString())).append("</string>\n");
        plist.append("        <string>--headless</string>\n");
        plist.append("        <string>up</string>\n");
        plist.append("    </array>\n");
        if (!searchPath.isBlank()) {
            plist.append("    <key>EnvironmentVariables</key>\n");
            plist.append("    <dict>\n");
            plist.append("        <key>PATH</key>\n");
            plist.append("        <string>").append(escapeXml(searchPath)).append("</string>\n");
            plist.append("    </dict>\n");
        }
        plist.append("    <key>RunAtLoad</key>\n");
        plist.append("    <true/>\n");
        plist.append("    <!-- A failed start (Docker Desktop not up yet) runs again a minute later. -->\n");
        plist.append("    <key>KeepAlive</key>\n");
        plist.append("    <dict>\n");
        plist.append("        <key>SuccessfulExit</key>\n");
        plist.append("        <false/>\n");
        plist.append("    </dict>\n");
        plist.append("    <key>ThrottleInterval</key>\n");
        plist.append("    <integer>").append(SECONDS_BETWEEN_ATTEMPTS).append("</integer>\n");
        plist.append("    <key>StandardOutPath</key>\n");
        plist.append("    <string>").append(escapeXml(logFile.toString())).append("</string>\n");
        plist.append("    <key>StandardErrorPath</key>\n");
        plist.append("    <string>").append(escapeXml(logFile.toString())).append("</string>\n");
        plist.append("</dict>\n");
        plist.append("</plist>\n");
        return plist.toString();
    }

    /**
     * @param launcherPath the absolute path of {@code servercraft.bat} (or the packaged
     *                     app's binary)
     * @param logFile      where the start's output goes
     * @return the Startup folder script's text, with Windows line endings, to be written
     *         as UTF-8
     */
    public String generateWindowsStartupScript(final Path launcherPath, final Path logFile) {
        Objects.requireNonNull(launcherPath, "launcherPath");
        Objects.requireNonNull(logFile, "logFile");
        final String quotedLauncher = "\"" + escapeBatchText(launcherPath.toString()) + "\"";
        final String quotedLogFile = "\"" + escapeBatchText(logFile.toString()) + "\"";
        final String[] scriptLines = {
            "@echo off",
            "rem Written by ServerCraft: starts the Minecraft server and its playit.gg tunnel",
            "rem when you log in. Turn it off with the \"Start when I log in\" switch in ServerCraft.",
            "rem The file is UTF-8, so a user folder with accents in its name reads right.",
            "chcp 65001 >nul",
            "setlocal",
            "set START_ATTEMPT=0",
            ":attempt",
            "set /a START_ATTEMPT+=1",
            "call " + quotedLauncher + " --headless up >> " + quotedLogFile + " 2>&1",
            "if not errorlevel 1 exit /b 0",
            "rem Docker Desktop may not be up yet: try again a minute later.",
            "if %START_ATTEMPT% geq " + MAXIMUM_START_ATTEMPTS + " exit /b 1",
            "timeout /t " + SECONDS_BETWEEN_ATTEMPTS + " /nobreak >nul",
            "goto attempt",
        };
        return String.join("\r\n", scriptLines) + "\r\n";
    }

    /**
     * Quotes one {@code ExecStart=} argument: backslashes and quotes escaped, {@code %}
     * doubled (a specifier otherwise) and {@code $} doubled (a variable otherwise).
     *
     * @param argument the raw argument, e.g. a path
     * @return the argument in double quotes, safe to put on an {@code Exec} line
     */
    static String quoteSystemdArgument(final String argument) {
        return "\"" + argument
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("%", "%%")
                .replace("$", "$$") + "\"";
    }

    /**
     * Quotes one {@code Environment=} assignment; systemd expands {@code %} there but not
     * {@code $}.
     *
     * @param assignment {@code NAME=value}
     * @return the assignment in double quotes
     */
    static String quoteSystemdEnvironment(final String assignment) {
        return "\"" + assignment
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("%", "%%") + "\"";
    }

    /**
     * @param text any text
     * @return the text with the five XML special characters escaped
     */
    static String escapeXml(final String text) {
        return text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    /**
     * @param text text that goes inside double quotes in a batch file
     * @return the text with {@code %} doubled, which cmd would otherwise expand
     */
    static String escapeBatchText(final String text) {
        return text.replace("%", "%%");
    }
}
