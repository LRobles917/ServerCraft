package io.github.lrobles917.servercraft.headless;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import io.github.lrobles917.servercraft.paths.AppPathsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link HeadlessMain}: {@code status} answers through the status service, bad usage
 * explains itself, and the not-yet-implemented lifecycle commands say so instead of
 * staying silent.
 */
class HeadlessMainTest {

    private static AppPathsService appPathsWithConfigDirectory(final Path configDirectory) {
        return new AppPathsService(
                Map.ofEntries(
                        Map.entry("HOME", configDirectory.toString()),
                        Map.entry("XDG_CONFIG_HOME", configDirectory.toString())),
                "Linux", configDirectory);
    }

    private static String runCapturingOutput(
            final List<String> arguments, final Path configDirectory) {
        final ByteArrayOutputStream capturedOutput = new ByteArrayOutputStream();
        final int exitCode = HeadlessMain.run(
                arguments,
                appPathsWithConfigDirectory(configDirectory),
                new PrintStream(capturedOutput, true, StandardCharsets.UTF_8));
        assertEquals(0, exitCode, "unexpected exit code; output: " + capturedOutput);
        return capturedOutput.toString(StandardCharsets.UTF_8);
    }

    @Test
    void statusPrintsTheServerStatus(@TempDir final Path configDirectory) {
        final String output = runCapturingOutput(List.of("status"), configDirectory);

        assertTrue(output.startsWith("status: "), "output was: " + output);
        assertTrue(output.contains("not configured"));
    }

    @Test
    void lifecycleCommandsExplainTheyAreNotAvailableYet(@TempDir final Path configDirectory) {
        for (final String commandName : new String[] {"up", "down", "logs", "backup"}) {
            final String output = runCapturingOutput(List.of(commandName), configDirectory);

            assertTrue(output.startsWith(commandName + ": not available yet"),
                    "output for " + commandName + " was: " + output);
        }
    }

    @Test
    void badUsageReturnsExitCodeTwoAndPrintsTheUsage(@TempDir final Path configDirectory) {
        final ByteArrayOutputStream capturedOutput = new ByteArrayOutputStream();
        final int exitCode = HeadlessMain.run(
                List.of("restart"),
                appPathsWithConfigDirectory(configDirectory),
                new PrintStream(capturedOutput, true, StandardCharsets.UTF_8));

        assertEquals(2, exitCode);
        final String output = capturedOutput.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("servercraft: "));
        assertTrue(output.contains("usage: servercraft --headless"));
    }
}
