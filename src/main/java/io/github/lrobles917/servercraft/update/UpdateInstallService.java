package io.github.lrobles917.servercraft.update;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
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
 * Installs a downloaded update the way the first installation was done.
 *
 * <p>On Linux the package manager replaces the package while ServerCraft is open; the
 * system asks for the password. On Windows an open app can't be replaced, so a small
 * script waits for ServerCraft to close, runs the installer and opens ServerCraft again.
 * Neither touches the Minecraft server, which runs in its container.
 */
public final class UpdateInstallService implements Service {

    static final String WINDOWS_SCRIPT_NAME = "install-update.cmd";
    static final String WINDOWS_RESULT_NAME = "install-result.txt";
    static final String WINDOWS_LOG_NAME = "install-update.log";

    /**
     * Fixed text: every path arrives as an environment variable, so no user folder name can
     * be misread as part of the script. A running ServerCraft, with or without a window,
     * keeps its {@code jvm.dll} open, which makes the append fail.
     */
    static final String WINDOWS_SCRIPT = String.join("\r\n",
            "@echo off",
            "rem Written by ServerCraft: installs an update as soon as ServerCraft has closed.",
            "setlocal",
            "set SECONDS_WAITED=0",
            ":wait",
            "2>nul (>>\"%SERVERCRAFT_LOCKED_FILE%\" (call )) && goto install",
            "set /a SECONDS_WAITED+=1",
            "if %SECONDS_WAITED% geq 60 (",
            "    >\"%SERVERCRAFT_RESULT_FILE%\" echo still-open",
            "    goto reopen",
            ")",
            "ping -n 2 127.0.0.1 >nul",
            "goto wait",
            ":install",
            "start \"\" /wait msiexec /i \"%SERVERCRAFT_INSTALLER%\" /passive /norestart"
                    + " /l*v \"%SERVERCRAFT_INSTALL_LOG%\"",
            "set INSTALL_RESULT=%ERRORLEVEL%",
            ">\"%SERVERCRAFT_RESULT_FILE%\" echo %INSTALL_RESULT%",
            ":reopen",
            "if defined SERVERCRAFT_REOPEN start \"\" /d \"%USERPROFILE%\" \"%SERVERCRAFT_REOPEN%\"",
            "");

    private static final Duration INSTALL_TIMEOUT = Duration.ofMinutes(15);
    /** What pkexec answers when the password window is closed or the password is wrong. */
    private static final List<Integer> NOT_AUTHORIZED_EXIT_CODES = List.of(126, 127);
    /** Windows Installer's "installed" and "installed, restart Windows to finish". */
    private static final List<String> WINDOWS_SUCCESS_RESULTS = List.of("0", "3010");

    private final Path updatesDirectory;
    private final Optional<Path> packagedAppPath;
    private final boolean isAdministrator;
    private final CommandRunner commandRunner;
    private final ProcessStarter processStarter;

    /**
     * @param updatesDirectory where the installer was downloaded; the Windows script and
     *                         its log go there too
     * @param packagedAppPath  the installed app's binary, or empty for a source checkout
     * @param isAdministrator  true when running as root, which needs no password
     * @param commandRunner    runs the Linux package manager
     * @param processStarter   starts the Windows script
     */
    public UpdateInstallService(
            final Path updatesDirectory,
            final Optional<Path> packagedAppPath,
            final boolean isAdministrator,
            final CommandRunner commandRunner,
            final ProcessStarter processStarter) {
        this.updatesDirectory = Objects.requireNonNull(updatesDirectory, "updatesDirectory");
        this.packagedAppPath = Objects.requireNonNull(packagedAppPath, "packagedAppPath");
        this.isAdministrator = isAdministrator;
        this.commandRunner = Objects.requireNonNull(commandRunner, "commandRunner");
        this.processStarter = Objects.requireNonNull(processStarter, "processStarter");
    }

    /**
     * @param installMethod    how this copy was installed
     * @param installerFile    the verified installer
     * @param reopenAfterwards true to open ServerCraft again after a Windows install
     * @return where the update stands, or a readable error; never throws
     */
    public OperationResult<InstallOutcome> installUpdate(
            final InstallMethod installMethod, final Path installerFile, final boolean reopenAfterwards) {
        Objects.requireNonNull(installMethod, "installMethod");
        Objects.requireNonNull(installerFile, "installerFile");
        return switch (installMethod) {
            case WINDOWS_INSTALLER -> scheduleWindowsInstall(installerFile, reopenAfterwards);
            case RPM_PACKAGE -> installPackage(List.of("dnf", "install", "-y", installerFile.toString()));
            case DEB_PACKAGE -> installPackage(List.of("apt-get", "install", "-y", installerFile.toString()));
            case BY_HAND -> OperationResult.failure(new UserFacingError(
                    "This copy can't update itself",
                    "ServerCraft can only update a copy that was installed with its Windows, .rpm or .deb"
                            + " installer.",
                    "",
                    "Download the new version from its release page."));
        };
    }

    private OperationResult<InstallOutcome> installPackage(final List<String> installCommand) {
        final List<String> command = new ArrayList<>(installCommand);
        if (!isAdministrator) {
            command.addFirst("pkexec");
        }
        final OperationResult<CommandOutput> commandResult = commandRunner.run(INSTALL_TIMEOUT, command);
        if (commandResult.isFailure()) {
            return OperationResult.failure(notInstalledError(
                    "The system's password window could not be opened.",
                    commandResult.getError().getTechnicalDetail()));
        }
        final CommandOutput commandOutput = commandResult.getValue();
        if (commandOutput.exitCode() == 0) {
            return OperationResult.success(InstallOutcome.INSTALLED);
        }
        if (!isAdministrator && NOT_AUTHORIZED_EXIT_CODES.contains(commandOutput.exitCode())) {
            return OperationResult.failure(notInstalledError(
                    "Installing needs an administrator's password, and none was given.",
                    commandOutput.output().trim()));
        }
        return OperationResult.failure(notInstalledError(
                "The package manager could not install it.", commandOutput.output().trim()));
    }

    private OperationResult<InstallOutcome> scheduleWindowsInstall(
            final Path installerFile, final boolean reopenAfterwards) {
        if (packagedAppPath.isEmpty()) {
            return installUpdate(InstallMethod.BY_HAND, installerFile, reopenAfterwards);
        }
        final Path appPath = packagedAppPath.get();
        try {
            Files.createDirectories(updatesDirectory);
            Files.deleteIfExists(updatesDirectory.resolve(WINDOWS_RESULT_NAME));
            Files.writeString(
                    updatesDirectory.resolve(WINDOWS_SCRIPT_NAME), WINDOWS_SCRIPT, StandardCharsets.US_ASCII);
            // The script is named without its folder: cmd would misread a folder with an "&".
            final ProcessBuilder scriptBuilder = new ProcessBuilder("cmd.exe", "/d", "/c", WINDOWS_SCRIPT_NAME)
                    .directory(updatesDirectory.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD);
            final Map<String, String> environment = scriptBuilder.environment();
            environment.put("SERVERCRAFT_LOCKED_FILE",
                    appPath.resolveSibling(Path.of("runtime", "bin", "server", "jvm.dll")).toString());
            environment.put("SERVERCRAFT_INSTALLER", installerFile.toString());
            environment.put("SERVERCRAFT_INSTALL_LOG", updatesDirectory.resolve(WINDOWS_LOG_NAME).toString());
            environment.put("SERVERCRAFT_RESULT_FILE", updatesDirectory.resolve(WINDOWS_RESULT_NAME).toString());
            environment.remove("SERVERCRAFT_REOPEN");
            if (reopenAfterwards) {
                environment.put("SERVERCRAFT_REOPEN", appPath.toString());
            }
            processStarter.startProcess(scriptBuilder);
            return OperationResult.success(InstallOutcome.INSTALLS_AFTER_CLOSING);
        } catch (final IOException | SecurityException startException) {
            return OperationResult.failure(notInstalledError(
                    "The installer could not be started.", startException.toString()));
        }
    }

    /**
     * Tells how the last Windows install ended, once. The installer runs while ServerCraft
     * is closed, so this is the first chance to say that it failed.
     *
     * @return what went wrong, or empty when nothing did
     */
    public Optional<UserFacingError> takeLastInstallProblem() {
        final Path resultFile = updatesDirectory.resolve(WINDOWS_RESULT_NAME);
        try {
            if (!Files.isRegularFile(resultFile)) {
                return Optional.empty();
            }
            final String installResult = Files.readString(resultFile, StandardCharsets.US_ASCII).trim();
            Files.delete(resultFile);
            if (WINDOWS_SUCCESS_RESULTS.contains(installResult)) {
                return Optional.empty();
            }
            return Optional.of(notInstalledError(
                    installResult.equals("still-open")
                            ? "Another ServerCraft was still running, so its files could not be replaced."
                            : "The Windows installer ended with code " + installResult + ".",
                    "Installer log: " + updatesDirectory.resolve(WINDOWS_LOG_NAME)));
        } catch (final IOException | SecurityException unreadableResult) {
            return Optional.empty();
        }
    }

    private static UserFacingError notInstalledError(final String reason, final String technicalDetail) {
        return new UserFacingError(
                "The update was not installed",
                reason + " You still have the version you had.",
                technicalDetail,
                "Press Update to try again, or download it from its release page.");
    }
}
