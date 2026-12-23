package io.github.lrobles917.servercraft.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link BootStartService}: the switch writes and removes each OS's entry, turns linger
 * on with the systemd unit and back off only if it turned it on, and never stops a
 * running server.
 */
class BootStartServiceTest {

    @TempDir
    Path homeDirectory;

    private Path launcher;
    private final List<String> ranCommands = new ArrayList<>();
    private final Map<String, OperationResult<CommandOutput>> answersByCommand = new HashMap<>();

    @BeforeEach
    void createLauncher() throws IOException {
        launcher = homeDirectory.resolve("Projects").resolve("ServerCraft").resolve("servercraft.sh");
        Files.createDirectories(launcher.getParent());
        Files.writeString(launcher, "#!/bin/sh\n");
    }

    private CommandRunner recordingRunner() {
        return (timeout, command) -> {
            final String commandLine = String.join(" ", command);
            ranCommands.add(commandLine);
            return answersByCommand.getOrDefault(commandLine, OperationResult.success(new CommandOutput(0, "")));
        };
    }

    private BootStartService serviceFor(final BootPlatform platform, final Optional<Path> launcherPath) {
        return new BootStartService(
                platform,
                Map.of("PATH", "/usr/local/bin:/usr/bin",
                        "XDG_CONFIG_HOME", homeDirectory.resolve(".config").toString(),
                        "APPDATA", homeDirectory.resolve("AppData").resolve("Roaming").toString()),
                homeDirectory,
                "luz",
                homeDirectory.resolve("logs"),
                launcherPath,
                recordingRunner());
    }

    private Path unitFile() {
        return homeDirectory.resolve(".config/systemd/user/servercraft.service");
    }

    private void answer(final String commandLine, final int exitCode, final String output) {
        answersByCommand.put(commandLine, OperationResult.success(new CommandOutput(exitCode, output)));
    }

    @Test
    void theLauncherComesFromTheBootstrapScriptThenThePackagedApp() throws IOException {
        final Path packagedApp = homeDirectory.resolve("ServerCraft.app-binary");
        Files.writeString(packagedApp, "");

        assertEquals(Optional.of(launcher), BootStartService.findLauncherPath(
                Map.of(BootStartService.LAUNCHER_ENVIRONMENT_VARIABLE, launcher.toString()), packagedApp.toString()));
        assertEquals(Optional.of(packagedApp), BootStartService.findLauncherPath(Map.of(), packagedApp.toString()));
        assertEquals(Optional.empty(), BootStartService.findLauncherPath(
                Map.of(BootStartService.LAUNCHER_ENVIRONMENT_VARIABLE, "servercraft.sh"), ""),
                "a relative path is not trusted");
        assertEquals(Optional.empty(), BootStartService.findLauncherPath(
                Map.of(BootStartService.LAUNCHER_ENVIRONMENT_VARIABLE, homeDirectory.resolve("gone.sh").toString()), ""),
                "a launcher that does not exist is not used");
    }

    @Test
    void theInstalledWindowsAppStartsThroughItsConsoleLauncher() throws IOException {
        final Path installDirectory = Files.createDirectories(homeDirectory.resolve("Programs").resolve("ServerCraft"));
        final Path windowLauncher = Files.writeString(installDirectory.resolve("ServerCraft.exe"), "");
        assertEquals(Optional.of(windowLauncher),
                BootStartService.findLauncherPath(Map.of(), windowLauncher.toString()));

        final Path consoleLauncher = Files.writeString(
                installDirectory.resolve(BootStartService.WINDOWS_CONSOLE_LAUNCHER_NAME), "");
        assertEquals(Optional.of(consoleLauncher),
                BootStartService.findLauncherPath(Map.of(), windowLauncher.toString()));
    }

    @Test
    void turningItOnWritesTheUnitEnablesItAndTurnsLingerOn() throws IOException {
        answer("loginctl show-user luz --property=Linger --value", 0, "no\n");

        final OperationResult<String> enableResult = serviceFor(BootPlatform.LINUX, Optional.of(launcher))
                .enableBootStart();

        assertTrue(enableResult.isSuccess(), enableResult.toString());
        assertTrue(enableResult.getValue().contains("starts when this PC boots"), enableResult.getValue());
        assertTrue(enableResult.getValue().contains("journalctl --user -u servercraft"), enableResult.getValue());
        assertEquals(List.of(
                "loginctl show-user luz --property=Linger --value",
                "systemctl --user daemon-reload",
                "systemctl --user enable servercraft.service",
                "loginctl enable-linger"), ranCommands);
        final String unit = Files.readString(unitFile(), StandardCharsets.UTF_8);
        assertTrue(unit.contains("ExecStart=\"" + launcher + "\" --headless up"), unit);
        assertTrue(unit.contains("Environment=\"PATH=/usr/local/bin:/usr/bin\""), unit);
        assertTrue(unit.contains(BootEntryGenerator.LINGER_MARKER + "yes"), unit);
        assertFalse(ranCommands.stream().anyMatch(command -> command.contains("start")),
                "turning it on does not start the server now");
    }

    @Test
    void lingerThatIsAlreadyOnIsLeftAlone() throws IOException {
        answer("loginctl show-user luz --property=Linger --value", 0, "yes\n");

        final OperationResult<String> enableResult = serviceFor(BootPlatform.LINUX, Optional.of(launcher))
                .enableBootStart();

        assertTrue(enableResult.isSuccess(), enableResult.toString());
        assertFalse(ranCommands.contains("loginctl enable-linger"));
        assertTrue(Files.readString(unitFile()).contains(BootEntryGenerator.LINGER_MARKER + "no"));
    }

    @Test
    void lingerThatCantBeTurnedOnStillStartsAtLogin() {
        answer("loginctl show-user luz --property=Linger --value", 0, "no\n");
        answer("loginctl enable-linger", 1, "Access denied");

        final OperationResult<String> enableResult = serviceFor(BootPlatform.LINUX, Optional.of(launcher))
                .enableBootStart();

        assertTrue(enableResult.isSuccess(), enableResult.toString());
        assertTrue(enableResult.getValue().contains("starts when you log in, but not before"), enableResult.getValue());
        assertTrue(enableResult.getValue().contains("Access denied"), enableResult.getValue());
    }

    @Test
    void systemdRefusingTheUnitIsAReadableError() {
        answer("systemctl --user enable servercraft.service", 1, "Failed to connect to bus");

        final OperationResult<String> enableResult = serviceFor(BootPlatform.LINUX, Optional.of(launcher))
                .enableBootStart();

        assertTrue(enableResult.isFailure());
        assertEquals("Start at boot not turned on", enableResult.getError().getErrorTitle());
        assertTrue(enableResult.getError().getErrorMessage().contains("Failed to connect to bus"));
        assertFalse(ranCommands.contains("loginctl enable-linger"));
    }

    @Test
    void withoutALauncherItCantBeTurnedOn() {
        final OperationResult<String> enableResult = serviceFor(BootPlatform.LINUX, Optional.empty())
                .enableBootStart();

        assertTrue(enableResult.isFailure());
        assertTrue(enableResult.getError().getSuggestedAction().contains("servercraft.sh"));
        assertEquals(List.of(), ranCommands);
        assertTrue(Files.notExists(unitFile()));
    }

    @Test
    void turningItOffDisablesRemovesAndUndoesLingerItTurnedOn() throws IOException {
        Files.createDirectories(unitFile().getParent());
        Files.writeString(unitFile(), new BootEntryGenerator().generateSystemdUnit(launcher, "", true));

        final OperationResult<String> disableResult = serviceFor(BootPlatform.LINUX, Optional.of(launcher))
                .disableBootStart();

        assertTrue(disableResult.isSuccess(), disableResult.toString());
        assertTrue(disableResult.getValue().contains("keeps running"), disableResult.getValue());
        assertEquals(List.of(
                "systemctl --user disable servercraft.service",
                "systemctl --user daemon-reload",
                "loginctl disable-linger"), ranCommands);
        assertTrue(Files.notExists(unitFile()));
        assertFalse(ranCommands.stream().anyMatch(command -> command.contains("stop")),
                "turning it off never stops a running server");
    }

    @Test
    void turningItOffLeavesLingerOnWhenItWasOnBefore() throws IOException {
        Files.createDirectories(unitFile().getParent());
        Files.writeString(unitFile(), new BootEntryGenerator().generateSystemdUnit(launcher, "", false));

        final OperationResult<String> disableResult = serviceFor(BootPlatform.LINUX, Optional.of(launcher))
                .disableBootStart();

        assertTrue(disableResult.isSuccess(), disableResult.toString());
        assertFalse(ranCommands.contains("loginctl disable-linger"));
    }

    @Test
    void theStateFollowsSystemd() {
        answer("systemctl --user is-enabled servercraft.service", 0, "enabled\n");
        final OperationResult<BootStartState> enabledState =
                serviceFor(BootPlatform.LINUX, Optional.of(launcher)).readBootStartState();
        answer("systemctl --user is-enabled servercraft.service", 1, "disabled\n");
        final OperationResult<BootStartState> disabledState =
                serviceFor(BootPlatform.LINUX, Optional.of(launcher)).readBootStartState();

        assertEquals(new BootStartState(true, true, ""), enabledState.getValue());
        assertEquals(new BootStartState(true, false, ""), disabledState.getValue());
    }

    @Test
    void withoutSystemdTheSwitchIsUnavailable() {
        answersByCommand.put("systemctl --user is-enabled servercraft.service",
                OperationResult.failure(new UserFacingError("missing", "'systemctl' is not installed", "", "")));

        final BootStartState state =
                serviceFor(BootPlatform.LINUX, Optional.of(launcher)).readBootStartState().getValue();

        assertFalse(state.isAvailable());
        assertTrue(state.unavailableReason().contains("systemd"), state.unavailableReason());
    }

    @Test
    void anEntryMadeElsewhereCanStillBeTurnedOffWithoutALauncher() {
        answer("systemctl --user is-enabled servercraft.service", 0, "enabled\n");

        final BootStartState state = serviceFor(BootPlatform.LINUX, Optional.empty()).readBootStartState().getValue();

        assertFalse(state.isAvailable());
        assertTrue(state.isEnabled());
    }

    @Test
    void onMacOsALaunchAgentRunsItAtLogin() throws IOException {
        final BootStartService service = serviceFor(BootPlatform.MAC, Optional.of(launcher));

        final OperationResult<String> enableResult = service.enableBootStart();

        final Path plistFile = homeDirectory.resolve("Library/LaunchAgents/io.github.lrobles917.servercraft.plist");
        assertTrue(enableResult.isSuccess(), enableResult.toString());
        assertEquals(plistFile, service.getEntryFile());
        assertTrue(Files.readString(plistFile).contains("<string>" + launcher + "</string>"));
        assertTrue(Files.isDirectory(homeDirectory.resolve("logs")), "launchd needs the log folder to exist");
        assertTrue(service.readBootStartState().getValue().isEnabled());
        assertEquals(List.of(), ranCommands);

        assertTrue(service.disableBootStart().isSuccess());
        assertTrue(Files.notExists(plistFile));
        assertFalse(service.readBootStartState().getValue().isEnabled());
    }

    @Test
    void onWindowsAStartupFolderScriptRunsItAtLogin() throws IOException {
        final BootStartService service = serviceFor(BootPlatform.WINDOWS, Optional.of(launcher));

        final OperationResult<String> enableResult = service.enableBootStart();

        final Path scriptFile = homeDirectory.resolve(
                "AppData/Roaming/Microsoft/Windows/Start Menu/Programs/Startup/ServerCraft.cmd");
        assertTrue(enableResult.isSuccess(), enableResult.toString());
        assertEquals(scriptFile, service.getEntryFile());
        assertTrue(Files.readString(scriptFile).contains("call \"" + launcher + "\" --headless up"));
        assertTrue(service.disableBootStart().isSuccess());
        assertTrue(Files.notExists(scriptFile));
    }

    @Test
    void theSwitchSaysWhenItStarts() {
        assertEquals("Start when this PC boots", BootPlatform.LINUX.getSwitchLabel());
        assertEquals("Start when I log in", BootPlatform.MAC.getSwitchLabel());
        assertEquals(BootPlatform.WINDOWS, BootPlatform.fromOperatingSystemName("Windows 11"));
        assertEquals(BootPlatform.MAC, BootPlatform.fromOperatingSystemName("Mac OS X"));
        assertEquals(BootPlatform.LINUX, BootPlatform.fromOperatingSystemName("Linux"));
    }
}
