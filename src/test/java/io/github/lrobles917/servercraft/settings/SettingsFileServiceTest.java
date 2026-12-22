package io.github.lrobles917.servercraft.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link SettingsFileService}: defaults for a missing file, a round trip, readable
 * errors for corrupt or invalid files, and deterministic output.
 */
class SettingsFileServiceTest {

    @Test
    void aMissingFileYieldsTheDefaults(@TempDir final Path configDirectory) {
        final OperationResult<ServerSettings> settingsResult =
                new SettingsFileService().readSettings(configDirectory.resolve("server.json"));

        assertTrue(settingsResult.isSuccess());
        final ServerSettings settings = settingsResult.getValue();
        assertEquals(ServerSettings.defaultSettings(), settings);
        assertEquals(Optional.empty(), settings.instanceDirectory());
        assertEquals(Optional.empty(), settings.memoryGigabytes());
        assertEquals(WorldType.SKY_VAULTS, settings.worldType());
        assertEquals(25565, settings.gamePort());
        assertEquals(24454, settings.voicePort());
    }

    @Test
    void writtenSettingsReadBackTheSame(@TempDir final Path configDirectory) throws IOException {
        final Path settingsFile = configDirectory.resolve("server.json");
        final ServerSettings settings = new ServerSettings(
                Optional.of(Path.of("/home/owner/Games/Minecraft_Mods/Instances/VH3R")),
                Optional.of(8),
                WorldType.NORMAL,
                25566,
                24455,
                "Our vault server",
                List.of("SneakyHelix", "AFriend"),
                List.of("SneakyHelix"),
                "hard",
                8);
        final SettingsFileService fileService = new SettingsFileService();

        assertTrue(fileService.writeSettings(settingsFile, settings).isSuccess());
        assertEquals(settings, fileService.readSettings(settingsFile).getValue());
    }

    @Test
    void theWrittenFileIsReadableAndDeterministic(@TempDir final Path configDirectory) throws IOException {
        final Path settingsFile = configDirectory.resolve("server.json");
        final SettingsFileService fileService = new SettingsFileService();

        assertTrue(fileService
                .writeSettings(settingsFile, ServerSettings.defaultSettings()).isSuccess());
        assertEquals("""
                {
                  "instanceDirectory": null,
                  "memoryGigabytes": null,
                  "worldType": "sky_vaults",
                  "gamePort": 25565,
                  "voicePort": 24454,
                  "motd": "A Vault Hunters Third Edition Remastered server",
                  "whitelistedPlayers": [],
                  "operators": [],
                  "difficulty": "normal",
                  "viewDistance": 10
                }
                """, Files.readString(settingsFile));
    }

    @Test
    void aCorruptFileIsAReadableError(@TempDir final Path configDirectory) throws IOException {
        final Path settingsFile = configDirectory.resolve("server.json");
        Files.writeString(settingsFile, "{ oops");

        final OperationResult<ServerSettings> settingsResult = new SettingsFileService().readSettings(settingsFile);

        assertTrue(settingsResult.isFailure());
        assertEquals("Settings could not be read", settingsResult.getError().getErrorTitle());
    }

    @Test
    void anUnknownWorldTypeIsAReadableError(@TempDir final Path configDirectory) throws IOException {
        final Path settingsFile = configDirectory.resolve("server.json");
        Files.writeString(settingsFile, """
                {
                  "worldType": "flat",
                  "gamePort": 25565,
                  "voicePort": 24454,
                  "motd": "x",
                  "whitelistedPlayers": [],
                  "operators": [],
                  "difficulty": "normal",
                  "viewDistance": 10
                }
                """);

        final OperationResult<ServerSettings> settingsResult = new SettingsFileService().readSettings(settingsFile);

        assertTrue(settingsResult.isFailure());
        assertEquals("Settings are not valid", settingsResult.getError().getErrorTitle());
        assertTrue(settingsResult.getError().getErrorMessage().contains("worldType"));
    }

    @Test
    void invalidSettingsAreRefusedOnWrite(@TempDir final Path configDirectory) {
        final Path settingsFile = configDirectory.resolve("server.json");
        final ServerSettings invalidSettings = new ServerSettings(
                Optional.empty(), Optional.empty(), WorldType.SKY_VAULTS,
                25565, 25565, "same port twice", List.of(), List.of(), "normal", 10);

        final OperationResult<Void> writeResult =
                new SettingsFileService().writeSettings(settingsFile, invalidSettings);

        assertTrue(writeResult.isFailure());
        assertTrue(writeResult.getError().getErrorMessage().contains("must differ"));
    }

    @Test
    void aPlayerNameThatIsNotAMinecraftNameIsRefused(@TempDir final Path configDirectory) {
        final ServerSettings settingsWithBadName = new ServerSettings(
                Optional.empty(), Optional.empty(), WorldType.SKY_VAULTS,
                25565, 24454, "names", List.of("ItBeRiver", "two words"), List.of(), "normal", 10);

        final OperationResult<Void> writeResult = new SettingsFileService()
                .writeSettings(configDirectory.resolve("server.json"), settingsWithBadName);

        assertTrue(writeResult.isFailure());
        assertTrue(writeResult.getError().getErrorMessage().contains("\"two words\" is not a Minecraft name"));
    }
}
