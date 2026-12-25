package io.github.lrobles917.servercraft.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.json.JsonFileService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link SettingsFileService}: defaults for a missing file, a round trip, readable
 * errors for corrupt or invalid files, and deterministic output.
 */
class SettingsFileServiceTest {

    private static OperationResult<Void> writeSettings(final Path settingsFile, final ServerSettings settings) {
        return new SettingsFileService().createJsonObject(settings)
                .flatMap(settingValues -> new JsonFileService().writeObject(settingsFile, settingValues));
    }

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
                Optional.of("hard"),
                Optional.of(8));
        final SettingsFileService fileService = new SettingsFileService();

        assertTrue(writeSettings(settingsFile, settings).isSuccess());
        assertEquals(settings, fileService.readSettings(settingsFile).getValue());
    }

    @Test
    void everyWorldTypeAndATypedIdReadBackTheSame(@TempDir final Path configDirectory) {
        final Path settingsFile = configDirectory.resolve("server.json");
        final SettingsFileService fileService = new SettingsFileService();
        for (final WorldType worldType : List.of(
                WorldType.SKY_VAULTS, WorldType.NORMAL, WorldType.FLAT, WorldType.LARGE_BIOMES,
                WorldType.AMPLIFIED, WorldType.FROM_PACK, WorldType.parse("some_mod:some_type").orElseThrow())) {
            final ServerSettings settings = new ServerSettings(
                    Optional.empty(), Optional.empty(), worldType, 25565, 24454, "Our server",
                    List.of(), List.of(), Optional.of("normal"), Optional.of(10));

            assertTrue(writeSettings(settingsFile, settings).isSuccess());
            assertEquals(settings, fileService.readSettings(settingsFile).getValue());
        }
    }

    @Test
    void theDefaultNameInTheServerListFollowsThePack() {
        assertEquals("A Vault Hunters Third Edition Remastered server",
                ServerSettings.createDefaultMotd("Vault Hunters Third Edition Remastered"));
        assertEquals("An Ambient Odyssey server", ServerSettings.createDefaultMotd("Ambient Odyssey"));
    }

    @Test
    void theWrittenFileIsReadableAndDeterministic(@TempDir final Path configDirectory) throws IOException {
        final Path settingsFile = configDirectory.resolve("server.json");
        final SettingsFileService fileService = new SettingsFileService();

        assertTrue(writeSettings(settingsFile, ServerSettings.defaultSettings()).isSuccess());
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
                  "viewDistance": 10,
                  "gameTunnelAddress": null,
                  "voiceTunnelAddress": null
                }
                """, Files.readString(settingsFile));
    }

    @Test
    void tunnelAddressesReadBackTheSame(@TempDir final Path configDirectory) {
        final Path settingsFile = configDirectory.resolve("server.json");
        final ServerSettings settings = new ServerSettings(
                Optional.empty(), Optional.of(8), WorldType.NORMAL, 25565, 24454, "Our vault server",
                List.of("SneakyHelix"), List.of(), Optional.of("normal"), Optional.of(10),
                new TunnelAddresses(Optional.of("edu-cgi.tun.ply.gg"), Optional.of("edu-imported.tun.ply.gg:49253")));
        final SettingsFileService fileService = new SettingsFileService();

        assertTrue(writeSettings(settingsFile, settings).isSuccess());
        assertEquals(settings, fileService.readSettings(settingsFile).getValue());
    }

    @Test
    void aFileFromBeforeTunnelsReadsAsNoTunnel(@TempDir final Path configDirectory) throws IOException {
        final Path settingsFile = configDirectory.resolve("server.json");
        Files.writeString(settingsFile, """
                {"instanceDirectory": null, "memoryGigabytes": 8, "worldType": "normal",
                 "gamePort": 25565, "voicePort": 24454, "motd": "Our vault server",
                 "whitelistedPlayers": ["SneakyHelix"], "operators": [], "difficulty": "normal",
                 "viewDistance": 10}
                """);

        final OperationResult<ServerSettings> readResult = new SettingsFileService().readSettings(settingsFile);

        assertTrue(readResult.isSuccess());
        assertEquals(TunnelAddresses.none(), readResult.getValue().tunnelAddresses());
    }

    @Test
    void blankTunnelAddressesMeanNoTunnel() {
        assertEquals(TunnelAddresses.none(), new TunnelAddresses(Optional.of("  "), Optional.of("")));
    }

    @Test
    void addressesFriendsCannotUseAreRefused(@TempDir final Path configDirectory) {
        final SettingsFileService fileService = new SettingsFileService();
        final ServerSettings badGameAddress = ServerSettings.defaultSettings();
        for (final TunnelAddresses badAddresses : List.of(
                new TunnelAddresses(Optional.of("https://edu-cgi.tun.ply.gg"), Optional.empty()),
                new TunnelAddresses(Optional.of("edu cgi"), Optional.empty()),
                new TunnelAddresses(Optional.empty(), Optional.of("edu-imported.tun.ply.gg")),
                new TunnelAddresses(Optional.empty(), Optional.of("edu-imported.tun.ply.gg:99999")))) {
            final ServerSettings settings = new ServerSettings(
                    badGameAddress.instanceDirectory(), badGameAddress.memoryGigabytes(), badGameAddress.worldType(),
                    badGameAddress.gamePort(), badGameAddress.voicePort(), badGameAddress.motd(),
                    badGameAddress.whitelistedPlayers(), badGameAddress.operators(), badGameAddress.difficulty(),
                    badGameAddress.viewDistance(), badAddresses);
            final OperationResult<Void> writeResult =
                    writeSettings(configDirectory.resolve("server.json"), settings);
            assertTrue(writeResult.isFailure(), badAddresses.toString());
            assertEquals("Settings are not valid", writeResult.getError().getErrorTitle());
        }
    }

    @Test
    void aGameAddressMayCarryAPort() {
        assertTrue(SettingsFileService.isGameAddress("edu-cgi.tun.ply.gg"));
        assertTrue(SettingsFileService.isGameAddress("edu-cgi.tun.ply.gg:56317"));
        assertTrue(SettingsFileService.isGameAddress("203.0.113.7:25565"));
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
                  "worldType": "Upside Down",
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
                25565, 25565, "same port twice", List.of(), List.of(), Optional.of("normal"), Optional.of(10));

        final OperationResult<Void> writeResult =
                writeSettings(settingsFile, invalidSettings);

        assertTrue(writeResult.isFailure());
        assertTrue(writeResult.getError().getErrorMessage().contains("must differ"));
    }

    @Test
    void aPlayerNameThatIsNotAMinecraftNameIsRefused(@TempDir final Path configDirectory) {
        final ServerSettings settingsWithBadName = new ServerSettings(
                Optional.empty(), Optional.empty(), WorldType.SKY_VAULTS,
                25565, 24454, "names", List.of("ItBeRiver", "two words"), List.of(), Optional.of("normal"), Optional.of(10));

        final OperationResult<Void> writeResult = writeSettings(configDirectory.resolve("server.json"), settingsWithBadName);

        assertTrue(writeResult.isFailure());
        assertTrue(writeResult.getError().getErrorMessage().contains("\"two words\" is not a Minecraft name"));
    }

    @Test
    void whatThePackDecidesReadsBackAsThat(@TempDir final Path configDirectory) {
        final Path settingsFile = configDirectory.resolve("server.json");
        final ServerSettings settings = ServerSettings.defaultSettings().withPackDefaults();

        assertTrue(writeSettings(settingsFile, settings).isSuccess());

        assertEquals(settings, new SettingsFileService().readSettings(settingsFile).getValue());
    }
}
