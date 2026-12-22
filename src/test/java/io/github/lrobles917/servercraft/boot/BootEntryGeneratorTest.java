package io.github.lrobles917.servercraft.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.ProcessCommandRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link BootEntryGenerator}: each OS's entry runs {@code <launcher> --headless up},
 * retries a failed start, and quotes paths so spaces and special characters survive.
 */
class BootEntryGeneratorTest {

    private static final Path LAUNCHER = Path.of("/home/luz/Projects/ServerCraft/servercraft.sh");

    private final BootEntryGenerator generator = new BootEntryGenerator();

    @Test
    void theSystemdUnitStartsUpAndStopsDown() {
        final String unit = generator.generateSystemdUnit(LAUNCHER, "/usr/local/bin:/usr/bin", true);

        assertTrue(unit.contains("ExecStart=\"/home/luz/Projects/ServerCraft/servercraft.sh\" --headless up\n"), unit);
        assertTrue(unit.contains("ExecStop=\"/home/luz/Projects/ServerCraft/servercraft.sh\" --headless down\n"), unit);
        assertTrue(unit.contains("Environment=\"PATH=/usr/local/bin:/usr/bin\"\n"), unit);
        assertTrue(unit.contains("Type=oneshot\nRemainAfterExit=yes\n"), unit);
        assertTrue(unit.contains("Restart=on-failure\nRestartSec=60s\n"), unit);
        assertTrue(unit.contains("StartLimitIntervalSec=1h\nStartLimitBurst=10\n"), unit);
        assertTrue(unit.contains("[Install]\nWantedBy=default.target\n"), unit);
        assertTrue(unit.contains(BootEntryGenerator.LINGER_MARKER + "yes\n"), unit);
    }

    @Test
    void theUnitRecordsWhenLingerWasAlreadyOn() {
        final String unit = generator.generateSystemdUnit(LAUNCHER, "/usr/bin", false);

        assertTrue(unit.contains(BootEntryGenerator.LINGER_MARKER + "no\n"), unit);
    }

    @Test
    void aBlankPathKeepsSystemdsOwn() {
        final String unit = generator.generateSystemdUnit(LAUNCHER, "", true);

        assertFalse(unit.contains("Environment="), unit);
    }

    @Test
    void systemdArgumentsEscapeQuotesSpecifiersAndVariables() {
        assertEquals("\"/home/a b/50%%/$$HOME/\\\"x\\\"\"",
                BootEntryGenerator.quoteSystemdArgument("/home/a b/50%/$HOME/\"x\""));
        assertEquals("\"PATH=/opt/50%%/$HOME\"",
                BootEntryGenerator.quoteSystemdEnvironment("PATH=/opt/50%/$HOME"));
    }

    @Test
    void systemdAcceptsTheGeneratedUnit(@TempDir final Path unitDirectory) throws IOException {
        final OperationResult<CommandOutput> versionResult =
                new ProcessCommandRunner().run(Duration.ofSeconds(10), List.of("systemd-analyze", "--version"));
        assumeTrue(versionResult.isSuccess() && versionResult.getValue().exitCode() == 0,
                "systemd-analyze is only on systemd machines");
        final Path launcher = unitDirectory.resolve("Server Craft").resolve("servercraft.sh");
        Files.createDirectories(launcher.getParent());
        Files.writeString(launcher, "#!/bin/sh\nexit 0\n");
        Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwx------"));
        final Path unitFile = unitDirectory.resolve(BootEntryGenerator.SYSTEMD_UNIT_NAME);
        Files.writeString(unitFile, generator.generateSystemdUnit(launcher, "/usr/bin:/bin", true),
                StandardCharsets.UTF_8);

        final OperationResult<CommandOutput> verifyResult = new ProcessCommandRunner().run(
                Duration.ofSeconds(30), List.of("systemd-analyze", "--user", "verify", unitFile.toString()));

        assertTrue(verifyResult.isSuccess(), verifyResult.toString());
        assertEquals(0, verifyResult.getValue().exitCode(), verifyResult.getValue().output());
        assertEquals("", verifyResult.getValue().output().trim(), "systemd printed a warning");
    }

    @Test
    void theLaunchAgentRunsAtLoadAndRetriesAFailedStart() {
        final String plist = generator.generateLaunchAgentPlist(
                Path.of("/Users/luz/Server & Craft/servercraft.sh"),
                "/opt/homebrew/bin:/usr/bin",
                Path.of("/Users/luz/Library/Logs/ServerCraft/start-on-its-own.log"));

        assertTrue(plist.contains("<string>" + BootEntryGenerator.LAUNCH_AGENT_LABEL + "</string>"), plist);
        assertTrue(plist.contains("<string>/Users/luz/Server &amp; Craft/servercraft.sh</string>\n"
                + "        <string>--headless</string>\n"
                + "        <string>up</string>"), plist);
        assertTrue(plist.contains("<key>PATH</key>\n        <string>/opt/homebrew/bin:/usr/bin</string>"), plist);
        assertTrue(plist.contains("<key>RunAtLoad</key>\n    <true/>"), plist);
        assertTrue(plist.contains("<key>SuccessfulExit</key>\n        <false/>"), plist);
        assertTrue(plist.contains("<key>ThrottleInterval</key>\n    <integer>60</integer>"), plist);
        assertTrue(plist.contains("start-on-its-own.log"), plist);
    }

    @Test
    void theWindowsScriptCallsTheLauncherAndRetries() {
        final String script = generator.generateWindowsStartupScript(
                Path.of("C:/Users/Luz/ServerCraft 100%/servercraft.bat"),
                Path.of("C:/Users/Luz/AppData/Roaming/ServerCraft/logs/start-on-its-own.log"));

        assertTrue(script.startsWith("@echo off\r\n"), script);
        assertTrue(script.contains("chcp 65001 >nul\r\n"), script);
        assertTrue(script.contains("call \"C:/Users/Luz/ServerCraft 100%%/servercraft.bat\" --headless up >> \""),
                script);
        assertTrue(script.contains("if %START_ATTEMPT% geq 10 exit /b 1\r\n"), script);
        assertTrue(script.contains("timeout /t 60 /nobreak >nul\r\ngoto attempt\r\n"), script);
        assertFalse(script.replace("\r\n", "").contains("\n"), "every line ends in CRLF");
    }
}
