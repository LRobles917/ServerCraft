package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ServerStatusService}: the settings file decides whether the server is
 * configured. Everything is injected, so no test reads the real config folder.
 */
class ServerStatusServiceTest {

    private static AppPathsService appPathsWithConfigDirectory(final Path configDirectory) {
        return new AppPathsService(
                Map.ofEntries(
                        Map.entry("HOME", configDirectory.toString()),
                        Map.entry("XDG_CONFIG_HOME", configDirectory.toString())),
                "Linux", configDirectory);
    }

    @Test
    void withoutASettingsFileTheServerIsNotConfigured(@TempDir final Path configDirectory) {
        final ServerStatusService statusService =
                new ServerStatusService(appPathsWithConfigDirectory(configDirectory));

        final OperationResult<ServerStatus> statusResult = statusService.getServerStatus();

        assertTrue(statusResult.isSuccess());
        assertFalse(statusResult.getValue().isConfigured());
        assertTrue(statusResult.getValue().summary().contains("not configured"));
    }

    @Test
    void withASettingsFileTheServerIsConfigured(
            @TempDir final Path configDirectory) throws IOException {
        Files.createDirectories(configDirectory.resolve("servercraft"));
        Files.writeString(configDirectory.resolve("servercraft/server.json"), "{}");
        final ServerStatusService statusService =
                new ServerStatusService(appPathsWithConfigDirectory(configDirectory));

        final OperationResult<ServerStatus> statusResult = statusService.getServerStatus();

        assertTrue(statusResult.isSuccess());
        assertTrue(statusResult.getValue().isConfigured());
        assertEquals(
                "configured, but the container is not managed yet (that arrives with #5)",
                statusResult.getValue().summary());
    }
}
