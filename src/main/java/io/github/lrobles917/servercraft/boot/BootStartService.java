package io.github.lrobles917.servercraft.boot;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;

/**
 * Turns "start the server on its own" on and off. The entry runs
 * {@code <launcher> --headless up}, which starts the server and its playit.gg tunnel,
 * then syncs the whitelist.
 *
 * <ul>
 *   <li>Linux: the systemd user service {@code servercraft.service}, enabled for
 *       {@code default.target}. ServerCraft also turns on linger, so the service starts at
 *       boot rather than at login, and turns linger back off only if it was the one that
 *       turned it on. Output goes to the journal. Its stop runs {@code --headless down},
 *       so a shutdown saves the world.</li>
 *   <li>macOS: a LaunchAgent in {@code ~/Library/LaunchAgents}, run at login.</li>
 *   <li>Windows: {@code ServerCraft.cmd} in the user's Startup folder, run at login with
 *       no admin rights needed.</li>
 * </ul>
 *
 * <p>Turning it off never stops a server that is running. The launcher is the path the
 * bootstrap script puts in {@value #LAUNCHER_ENVIRONMENT_VARIABLE} (or the packaged app's
 * binary), so the entry opens ServerCraft the same way the user does.
 */
public final class BootStartService implements Service {

    /** Set by {@code servercraft.sh} and {@code servercraft.bat} to their own path. */
    public static final String LAUNCHER_ENVIRONMENT_VARIABLE = "SERVERCRAFT_LAUNCHER";

    /** The system property jpackage sets to the packaged app's binary (#11). */
    public static final String PACKAGED_APP_PATH_PROPERTY = "jpackage.app-path";

    /**
     * The installed Windows app's launcher with a console, next to {@code ServerCraft.exe}.
     * The main launcher has none, so what {@code --headless} prints would be lost.
     */
    public static final String WINDOWS_CONSOLE_LAUNCHER_NAME = "ServerCraft-headless.exe";

    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(30);
    private static final String BOOT_LOG_FILE_NAME = "start-on-its-own.log";

    private final BootPlatform platform;
    private final Map<String, String> environment;
    private final Path userHome;
    private final String userName;
    private final Path logDirectory;
    private final Optional<Path> launcherPath;
    private final CommandRunner commandRunner;
    private final BootEntryGenerator entryGenerator = new BootEntryGenerator();

    /**
     * @param platform      which OS's entry to manage
     * @param environment   the process environment, for {@code PATH},
     *                      {@code XDG_CONFIG_HOME} and {@code APPDATA}
     * @param userHome      the user's home directory
     * @param userName      the login name, for {@code loginctl}
     * @param logDirectory  where macOS and Windows write the start's output
     * @param launcherPath  the launcher to run, from {@link #findLauncherPath}; empty when
     *                      ServerCraft was not opened through a launcher
     * @param commandRunner runs {@code systemctl} and {@code loginctl}
     */
    public BootStartService(
            final BootPlatform platform,
            final Map<String, String> environment,
            final Path userHome,
            final String userName,
            final Path logDirectory,
            final Optional<Path> launcherPath,
            final CommandRunner commandRunner) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
        this.userHome = Objects.requireNonNull(userHome, "userHome");
        this.userName = Objects.requireNonNull(userName, "userName");
        this.logDirectory = Objects.requireNonNull(logDirectory, "logDirectory");
        this.launcherPath = Objects.requireNonNull(launcherPath, "launcherPath");
        this.commandRunner = Objects.requireNonNull(commandRunner, "commandRunner");
    }

    /**
     * @param logDirectory  where macOS and Windows write the start's output
     * @param commandRunner runs {@code systemctl} and {@code loginctl}
     * @return the service for the machine and the launcher this process runs from
     */
    public static BootStartService forCurrentSystem(final Path logDirectory, final CommandRunner commandRunner) {
        final Map<String, String> environment = System.getenv();
        return new BootStartService(
                BootPlatform.fromOperatingSystemName(System.getProperty("os.name", "")),
                environment,
                Path.of(System.getProperty("user.home")),
                System.getProperty("user.name", ""),
                logDirectory,
                findLauncherPath(environment, System.getProperty(PACKAGED_APP_PATH_PROPERTY, "")),
                commandRunner);
    }

    /**
     * Finds what opened ServerCraft. The bootstrap script's path comes first, then the
     * packaged app's binary, or the {@value #WINDOWS_CONSOLE_LAUNCHER_NAME} beside it.
     *
     * @param environment     the process environment
     * @param packagedAppPath the {@value #PACKAGED_APP_PATH_PROPERTY} property, or blank
     * @return the launcher's absolute path when it names an existing file
     */
    public static Optional<Path> findLauncherPath(
            final Map<String, String> environment, final String packagedAppPath) {
        for (final String candidate : List.of(
                environment.getOrDefault(LAUNCHER_ENVIRONMENT_VARIABLE, ""), packagedAppPath)) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            try {
                final Path candidatePath = Path.of(candidate);
                if (candidatePath.isAbsolute() && Files.isRegularFile(candidatePath)) {
                    return Optional.of(preferConsoleLauncher(candidatePath.normalize()));
                }
            } catch (final RuntimeException unusablePath) {
                // An odd value is simply not a launcher; try the next one.
            }
        }
        return Optional.empty();
    }

    /** Only the Windows installer ships the console launcher, so no OS check is needed. */
    private static Path preferConsoleLauncher(final Path launcher) {
        final Path consoleLauncher = launcher.resolveSibling(WINDOWS_CONSOLE_LAUNCHER_NAME);
        return Files.isRegularFile(consoleLauncher) ? consoleLauncher : launcher;
    }

    /**
     * @return which OS's entry this manages, for the switch's label
     */
    public BootPlatform getPlatform() {
        return platform;
    }

    /**
     * @return the file the entry lives in: the unit, the plist or the Startup script
     */
    public Path getEntryFile() {
        return switch (platform) {
            case LINUX -> resolveFromEnvironment("XDG_CONFIG_HOME", userHome.resolve(".config"))
                    .resolve("systemd").resolve("user").resolve(BootEntryGenerator.SYSTEMD_UNIT_NAME);
            case MAC -> userHome.resolve("Library").resolve("LaunchAgents")
                    .resolve(BootEntryGenerator.LAUNCH_AGENT_LABEL + ".plist");
            case WINDOWS -> resolveFromEnvironment(
                    "APPDATA", userHome.resolve("AppData").resolve("Roaming"))
                    .resolve("Microsoft").resolve("Windows").resolve("Start Menu").resolve("Programs")
                    .resolve("Startup").resolve(BootEntryGenerator.WINDOWS_STARTUP_SCRIPT_NAME);
        };
    }

    /**
     * Says whether the entry is in place and whether it can be turned on from here. It
     * can always be turned off once it is on.
     *
     * @return the state, or a readable error; never throws
     */
    public OperationResult<BootStartState> readBootStartState() {
        try {
            if (platform == BootPlatform.LINUX) {
                final OperationResult<CommandOutput> enabledResult =
                        runCommand("systemctl", "--user", "is-enabled", BootEntryGenerator.SYSTEMD_UNIT_NAME);
                if (enabledResult.isFailure()) {
                    return OperationResult.success(new BootStartState(false, false,
                            "This PC has no systemd user services, so ServerCraft can't start the server"
                                    + " at boot."));
                }
                final boolean isEnabled = enabledResult.getValue().output().trim().equals("enabled");
                return OperationResult.success(describeState(isEnabled));
            }
            return OperationResult.success(describeState(Files.isRegularFile(getEntryFile())));
        } catch (final SecurityException | UncheckedIOException checkException) {
            return OperationResult.failure(new UserFacingError(
                    "Couldn't check " + getStartMoment(),
                    "ServerCraft could not tell whether the server starts " + getStartMoment() + ".",
                    checkException.toString(),
                    "Try again; if it keeps failing, check " + getEntryFile().getParent() + "."));
        }
    }

    /**
     * Puts the entry in place. It does not start the server now.
     *
     * @return a line for the log saying what changed and where the output goes, or a
     *         readable error; never throws
     */
    public OperationResult<String> enableBootStart() {
        if (launcherPath.isEmpty()) {
            return OperationResult.failure(new UserFacingError(
                    "Can't start the server " + getStartMoment(),
                    "ServerCraft can't tell which launcher opened it, so it doesn't know what to run "
                            + getStartMoment() + ".",
                    LAUNCHER_ENVIRONMENT_VARIABLE + " is not set",
                    "Open ServerCraft with servercraft.sh (servercraft.bat on Windows), then turn this on."));
        }
        try {
            return switch (platform) {
                case LINUX -> enableSystemdUnit(launcherPath.get());
                case MAC -> enableEntryFile(entryGenerator.generateLaunchAgentPlist(
                        launcherPath.get(), environment.getOrDefault("PATH", ""), getBootLogFile()));
                case WINDOWS -> enableEntryFile(entryGenerator.generateWindowsStartupScript(
                        launcherPath.get(), getBootLogFile()));
            };
        } catch (final IOException | SecurityException | UncheckedIOException writeException) {
            return OperationResult.failure(new UserFacingError(
                    "Start " + getStartMoment() + " not turned on",
                    "ServerCraft could not write " + getEntryFile().getFileName() + ".",
                    writeException.toString(),
                    "Check that " + getEntryFile().getParent() + " is writable, then try again."));
        }
    }

    /**
     * Removes the entry. A server that is running keeps running.
     *
     * @return a line for the log, or a readable error; never throws
     */
    public OperationResult<String> disableBootStart() {
        try {
            if (platform == BootPlatform.LINUX) {
                return disableSystemdUnit();
            }
            Files.deleteIfExists(getEntryFile());
            return OperationResult.success("The server no longer starts when you log in. If it is running"
                    + " now, it keeps running.");
        } catch (final IOException | SecurityException | UncheckedIOException deleteException) {
            return OperationResult.failure(new UserFacingError(
                    "Start " + getStartMoment() + " not turned off",
                    "ServerCraft could not remove " + getEntryFile().getFileName() + ".",
                    deleteException.toString(),
                    "Delete " + getEntryFile() + " by hand, or try again."));
        }
    }

    private OperationResult<String> enableSystemdUnit(final Path launcher) throws IOException {
        final OperationResult<CommandOutput> lingerResult =
                runCommand("loginctl", "show-user", userName, "--property=Linger", "--value");
        final boolean isLingerAlreadyOn = lingerResult.isSuccess()
                && lingerResult.getValue().exitCode() == 0
                && lingerResult.getValue().output().trim().equals("yes");
        writeAtomically(getEntryFile(), entryGenerator.generateSystemdUnit(
                launcher, environment.getOrDefault("PATH", ""), !isLingerAlreadyOn));
        final OperationResult<CommandOutput> reloadResult = runCommand("systemctl", "--user", "daemon-reload");
        if (!hasSucceeded(reloadResult)) {
            return OperationResult.failure(systemdError("turned on", "systemctl --user daemon-reload", reloadResult));
        }
        final OperationResult<CommandOutput> enableResult =
                runCommand("systemctl", "--user", "enable", BootEntryGenerator.SYSTEMD_UNIT_NAME);
        if (!hasSucceeded(enableResult)) {
            return OperationResult.failure(systemdError("turned on", "systemctl --user enable", enableResult));
        }
        final String outputNote = " Its output is in: journalctl --user -u servercraft";
        if (isLingerAlreadyOn) {
            return OperationResult.success("The server now starts when this PC boots, before anyone logs in."
                    + outputNote);
        }
        final OperationResult<CommandOutput> lingerOnResult = runCommand("loginctl", "enable-linger");
        if (!hasSucceeded(lingerOnResult)) {
            return OperationResult.success("The server now starts when you log in, but not before:"
                    + " turning on linger failed (" + describeOutput(lingerOnResult) + "). Run"
                    + " loginctl enable-linger in a terminal to start it at boot." + outputNote);
        }
        return OperationResult.success("The server now starts when this PC boots, before anyone logs in"
                + " (linger turned on)." + outputNote);
    }

    private OperationResult<String> disableSystemdUnit() throws IOException {
        final Path unitFile = getEntryFile();
        final boolean hasTurnedOnLinger = Files.isRegularFile(unitFile)
                && Files.readString(unitFile, StandardCharsets.UTF_8)
                        .contains(BootEntryGenerator.LINGER_MARKER + "yes");
        if (Files.isRegularFile(unitFile)) {
            final OperationResult<CommandOutput> disableResult =
                    runCommand("systemctl", "--user", "disable", BootEntryGenerator.SYSTEMD_UNIT_NAME);
            if (!hasSucceeded(disableResult)) {
                return OperationResult.failure(
                        systemdError("turned off", "systemctl --user disable", disableResult));
            }
        }
        Files.deleteIfExists(unitFile);
        // A reload that fails only leaves systemd's memory stale; the unit is disabled.
        runCommand("systemctl", "--user", "daemon-reload");
        final String stoppedNote = "The server no longer starts at boot. If it is running now, it keeps running.";
        if (!hasTurnedOnLinger) {
            return OperationResult.success(stoppedNote);
        }
        final OperationResult<CommandOutput> lingerOffResult = runCommand("loginctl", "disable-linger");
        if (!hasSucceeded(lingerOffResult)) {
            return OperationResult.success(stoppedNote + " Linger is still on (" + describeOutput(lingerOffResult)
                    + "); loginctl disable-linger turns it off.");
        }
        return OperationResult.success(stoppedNote + " Linger is off again, as it was before.");
    }

    private OperationResult<String> enableEntryFile(final String entryText) throws IOException {
        Files.createDirectories(logDirectory);
        writeAtomically(getEntryFile(), entryText);
        return OperationResult.success("The server now starts when you log in. Its output goes to "
                + getBootLogFile() + ".");
    }

    private BootStartState describeState(final boolean isEnabled) {
        return launcherPath.isPresent()
                ? new BootStartState(true, isEnabled, "")
                : new BootStartState(false, isEnabled,
                        "Open ServerCraft with servercraft.sh (servercraft.bat on Windows) to turn this on.");
    }

    private String getStartMoment() {
        return platform == BootPlatform.LINUX ? "at boot" : "at login";
    }

    private Path getBootLogFile() {
        return logDirectory.resolve(BOOT_LOG_FILE_NAME);
    }

    private Path resolveFromEnvironment(final String variableName, final Path fallback) {
        final String variableValue = environment.getOrDefault(variableName, "");
        return variableValue.isBlank() ? fallback : Path.of(variableValue);
    }

    private OperationResult<CommandOutput> runCommand(final String... command) {
        return commandRunner.run(COMMAND_TIMEOUT, List.of(command));
    }

    private static boolean hasSucceeded(final OperationResult<CommandOutput> commandResult) {
        return commandResult.isSuccess() && commandResult.getValue().exitCode() == 0;
    }

    private static String describeOutput(final OperationResult<CommandOutput> commandResult) {
        if (commandResult.isFailure()) {
            return commandResult.getError().getErrorMessage();
        }
        final String output = commandResult.getValue().output().trim();
        return output.isEmpty() ? "exit code " + commandResult.getValue().exitCode() : output;
    }

    private UserFacingError systemdError(
            final String change, final String command, final OperationResult<CommandOutput> commandResult) {
        return new UserFacingError(
                "Start at boot not " + change,
                "systemd refused: " + describeOutput(commandResult),
                command,
                "Check that systemd user services work (systemctl --user status), then try again.");
    }

    private static void writeAtomically(final Path targetFile, final String content) throws IOException {
        Files.createDirectories(targetFile.getParent());
        final Path temporaryFile = targetFile.resolveSibling(targetFile.getFileName() + ".tmp");
        Files.writeString(temporaryFile, content, StandardCharsets.UTF_8);
        try {
            Files.move(temporaryFile, targetFile,
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (final AtomicMoveNotSupportedException noAtomicMove) {
            Files.move(temporaryFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporaryFile);
        }
    }
}
