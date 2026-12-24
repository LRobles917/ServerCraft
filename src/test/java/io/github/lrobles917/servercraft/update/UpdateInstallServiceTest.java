package io.github.lrobles917.servercraft.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link UpdateInstallService} and {@link InstallMethodService} with nothing really
 * installed: which command each kind of computer gets, and what a failure says.
 */
class UpdateInstallServiceTest {

    @TempDir
    Path updatesDirectory;

    private final List<List<String>> recordedCommands = new ArrayList<>();
    private final List<ProcessBuilder> startedProcesses = new ArrayList<>();

    private CommandRunner runnerAnswering(final int exitCode, final String output) {
        return (timeout, command) -> {
            recordedCommands.add(List.copyOf(command));
            return OperationResult.success(new CommandOutput(exitCode, output));
        };
    }

    private UpdateInstallService service(final boolean isAdministrator, final CommandRunner commandRunner) {
        return new UpdateInstallService(updatesDirectory,
                Optional.of(updatesDirectory.resolve("ServerCraftApp").resolve("ServerCraft.exe")),
                isAdministrator, commandRunner, processBuilder -> {
                    startedProcesses.add(processBuilder);
                    return null;
                });
    }

    @Test
    void linuxPackagesAreInstalledByThePackageManagerAfterAskingForThePassword() {
        final Path packageFile = updatesDirectory.resolve("ServerCraft-1.10.0-linux-x86_64.rpm");

        assertEquals(InstallOutcome.INSTALLED, service(false, runnerAnswering(0, ""))
                .installUpdate(InstallMethod.RPM_PACKAGE, packageFile, true).getValue());
        assertEquals(InstallOutcome.INSTALLED, service(false, runnerAnswering(0, ""))
                .installUpdate(InstallMethod.DEB_PACKAGE, packageFile, true).getValue());
        assertEquals(InstallOutcome.INSTALLED, service(true, runnerAnswering(0, ""))
                .installUpdate(InstallMethod.RPM_PACKAGE, packageFile, true).getValue());

        assertEquals(List.of(
                List.of("pkexec", "dnf", "install", "-y", packageFile.toString()),
                List.of("pkexec", "apt-get", "install", "-y", packageFile.toString()),
                List.of("dnf", "install", "-y", packageFile.toString())), recordedCommands);
    }

    @Test
    void closingThePasswordWindowSaysThatNothingChanged() {
        final UserFacingError cancelledError = service(false, runnerAnswering(126, "Request dismissed"))
                .installUpdate(InstallMethod.RPM_PACKAGE, updatesDirectory, true).getError();
        final UserFacingError packageError = service(false, runnerAnswering(1, "disk full"))
                .installUpdate(InstallMethod.RPM_PACKAGE, updatesDirectory, true).getError();

        assertTrue(cancelledError.getErrorMessage().contains("password"));
        assertTrue(cancelledError.getErrorMessage().contains("You still have the version you had."));
        assertTrue(packageError.getErrorMessage().contains("package manager"));
        assertEquals("disk full", packageError.getTechnicalDetail());
    }

    @Test
    void windowsWaitsForServerCraftToCloseAndPathsStayOutOfTheScript() throws IOException {
        final Path installerFile = updatesDirectory.resolve("ServerCraft-1.10.0-windows-x64.msi");

        assertEquals(InstallOutcome.INSTALLS_AFTER_CLOSING, service(false, runnerAnswering(0, ""))
                .installUpdate(InstallMethod.WINDOWS_INSTALLER, installerFile, true).getValue());

        final ProcessBuilder scriptProcess = startedProcesses.getFirst();
        final Map<String, String> environment = scriptProcess.environment();
        assertEquals(List.of("cmd.exe", "/d", "/c", "install-update.cmd"), scriptProcess.command());
        assertEquals(updatesDirectory.toFile(), scriptProcess.directory());
        assertEquals(installerFile.toString(), environment.get("SERVERCRAFT_INSTALLER"));
        assertTrue(environment.get("SERVERCRAFT_REOPEN").endsWith("ServerCraft.exe"));
        assertTrue(environment.get("SERVERCRAFT_LOCKED_FILE").endsWith("jvm.dll"));
        final String scriptText = Files.readString(updatesDirectory.resolve("install-update.cmd"));
        assertFalse(scriptText.contains(updatesDirectory.toString()));
        assertEquals(List.of(), recordedCommands);
    }

    @Test
    void aHeadlessWindowsUpdateDoesNotOpenTheWindow() {
        service(false, runnerAnswering(0, ""))
                .installUpdate(InstallMethod.WINDOWS_INSTALLER, updatesDirectory.resolve("new.msi"), false);

        assertFalse(startedProcesses.getFirst().environment().containsKey("SERVERCRAFT_REOPEN"));
    }

    @Test
    void aFailedWindowsInstallIsToldOnceAtTheNextStart() throws IOException {
        final UpdateInstallService service = service(false, runnerAnswering(0, ""));
        final Path resultFile = updatesDirectory.resolve("install-result.txt");
        assertEquals(Optional.empty(), service.takeLastInstallProblem());

        Files.writeString(resultFile, "0\r\n");
        assertEquals(Optional.empty(), service.takeLastInstallProblem());
        Files.writeString(resultFile, "3010\r\n");
        assertEquals(Optional.empty(), service.takeLastInstallProblem());
        Files.writeString(resultFile, "1603\r\n");
        assertTrue(service.takeLastInstallProblem().orElseThrow().getErrorMessage().contains("code 1603"));
        assertEquals(Optional.empty(), service.takeLastInstallProblem());
        Files.writeString(resultFile, "still-open\r\n");
        assertTrue(service.takeLastInstallProblem().orElseThrow().getErrorMessage().contains("still running"));
    }

    private InstallMethod detect(
            final String operatingSystem, final String architecture, final boolean isPackaged,
            final List<String> workingCommands) {
        final CommandRunner commandRunner = (timeout, command) -> OperationResult.success(
                new CommandOutput(workingCommands.contains(command.getFirst()) ? 0 : 1, ""));
        return new InstallMethodService(operatingSystem, architecture,
                isPackaged ? Optional.of(Path.of("/opt/servercraft/bin/ServerCraft")) : Optional.empty(),
                commandRunner).detectInstallMethod();
    }

    @Test
    void onlyAnInstalledCopyUpdatesItself() {
        assertEquals(InstallMethod.WINDOWS_INSTALLER, detect("Windows 11", "amd64", true, List.of()));
        assertEquals(InstallMethod.RPM_PACKAGE, detect("Linux", "amd64", true, List.of("rpm", "dnf")));
        assertEquals(InstallMethod.DEB_PACKAGE, detect("Linux", "amd64", true, List.of("dpkg", "apt-get")));

        assertEquals(InstallMethod.BY_HAND, detect("Windows 11", "amd64", false, List.of()));
        assertEquals(InstallMethod.BY_HAND, detect("Linux", "amd64", false, List.of("rpm", "dnf")));
        assertEquals(InstallMethod.BY_HAND, detect("Linux", "amd64", true, List.of("dnf")),
                "a copy the package manager doesn't own is left alone");
        assertEquals(InstallMethod.BY_HAND, detect("Linux", "aarch64", true, List.of("rpm", "dnf")));
        assertEquals(InstallMethod.BY_HAND, detect("Mac OS X", "aarch64", true, List.of()));
    }
}
