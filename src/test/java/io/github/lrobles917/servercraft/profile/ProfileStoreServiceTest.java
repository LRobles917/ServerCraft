package io.github.lrobles917.servercraft.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModLoader;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.TunnelAddresses;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ProfileStoreService}: the single server from before #39 becomes the first
 * profile, also when that was interrupted; more servers can be saved next to it; and a
 * missing or broken file is a readable error that hides nothing.
 */
class ProfileStoreServiceTest {

    private static final String FIRST_ID = "vault-hunters-third-edition-remastered";

    /** A server.json from before #39, with a value of every kind changed from its default. */
    private static final String SINGLE_SERVER_JSON = """
            {
              "instanceDirectory": "/games/pack",
              "memoryGigabytes": 9,
              "worldType": "flat",
              "gamePort": 25570,
              "voicePort": 24460,
              "motd": "Our vault server",
              "whitelistedPlayers": ["PlayerOne", "PlayerTwo"],
              "operators": ["PlayerOne"],
              "difficulty": "hard",
              "viewDistance": 8,
              "gameTunnelAddress": "name.tun.ply.gg",
              "voiceTunnelAddress": "name.tun.ply.gg:49253"
            }
            """;

    private static final ResolvedPack BUILT_IN_PACK =
            new PackResolutionService(new ModClassificationService()).resolvePack(Optional.empty()).getValue();

    private static final ServerSettings SINGLE_SERVER_SETTINGS = new ServerSettings(
            Optional.of(Path.of("/games/pack")), Optional.of(9), WorldType.FLAT, 25570, 24460,
            "Our vault server", List.of("PlayerOne", "PlayerTwo"), List.of("PlayerOne"), Optional.of("hard"), Optional.of(8),
            new TunnelAddresses(Optional.of("name.tun.ply.gg"), Optional.of("name.tun.ply.gg:49253")));

    @TempDir
    Path homeDirectory;

    private Path configDirectory;
    private Path dataDirectory;
    private ProfileStoreService profileStore;

    @BeforeEach
    void setUp() throws IOException {
        configDirectory = homeDirectory.resolve("config/servercraft");
        dataDirectory = homeDirectory.resolve("data/servercraft");
        profileStore = new ProfileStoreService(new AppPathsService(
                Map.of("HOME", homeDirectory.toString(),
                        "XDG_CONFIG_HOME", homeDirectory.resolve("config").toString(),
                        "XDG_DATA_HOME", homeDirectory.resolve("data").toString(),
                        "XDG_CACHE_HOME", homeDirectory.resolve("cache").toString()),
                "Linux", homeDirectory));
        Files.createDirectories(configDirectory);
    }

    private void writeSingleServerFile() throws IOException {
        Files.writeString(configDirectory.resolve("server.json"), SINGLE_SERVER_JSON);
    }

    private Path getProfileFile(final String id) {
        return configDirectory.resolve("profiles").resolve(id).resolve("profile.json");
    }

    private OperationResult<ServerProfile> createProfile(final String name) {
        return profileStore.loadActiveProfile().flatMap(activeProfile -> profileStore.createProfile(
                name,
                activeProfile.settings().createSettingsForNewServer(
                        Optional.empty(), name.trim(), WorldType.SKY_VAULTS),
                BUILT_IN_PACK));
    }

    private static <T> T requireSuccess(final OperationResult<T> result) {
        assertTrue(result.isSuccess(), () -> result.isFailure() ? result.getError().toString() : "");
        return result.getValue();
    }

    @Test
    void beforeSetupThereAreDefaultsAndNothingIsWritten() throws IOException {
        assertFalse(profileStore.isConfigured());
        assertEquals(ServerSettings.defaultSettings(), requireSuccess(profileStore.loadActiveProfile()).settings());
        assertEquals(List.of(), requireSuccess(profileStore.listProfiles()));
        assertTrue(createProfile("Second world").isFailure());

        try (var configFiles = Files.list(configDirectory)) {
            assertEquals(0, configFiles.count());
        }
    }

    @Test
    void theSingleServerBecomesTheFirstProfileWithItsWorldWhereItWas() throws IOException {
        writeSingleServerFile();
        assertTrue(profileStore.isConfigured());

        final ServerProfile profile = requireSuccess(profileStore.loadActiveProfile());

        assertEquals(new ServerProfile(
                FIRST_ID, "Vault Hunters Third Edition Remastered", "data", SINGLE_SERVER_SETTINGS,
                Optional.empty()), profile);
        assertEquals(dataDirectory.resolve("data"), profileStore.getHostPaths(profile).serverWorldDirectory());
        assertEquals(SINGLE_SERVER_JSON, Files.readString(configDirectory.resolve("server.json")));
        assertEquals("""
                {
                  "activeProfile": "vault-hunters-third-edition-remastered",
                  "gamePort": 25570,
                  "voicePort": 24460,
                  "gameTunnelAddress": "name.tun.ply.gg",
                  "voiceTunnelAddress": "name.tun.ply.gg:49253"
                }
                """, Files.readString(configDirectory.resolve("host.json")));
        assertEquals("""
                {
                  "name": "Vault Hunters Third Edition Remastered",
                  "worldFolder": "data",
                  "instanceDirectory": "/games/pack",
                  "memoryGigabytes": 9,
                  "worldType": "flat",
                  "motd": "Our vault server",
                  "whitelistedPlayers": [
                    "PlayerOne",
                    "PlayerTwo"
                  ],
                  "operators": [
                    "PlayerOne"
                  ],
                  "difficulty": "hard",
                  "viewDistance": 8
                }
                """, Files.readString(getProfileFile(FIRST_ID)));
    }

    @Test
    void anInterruptedConversionRunsAgain() throws IOException {
        writeSingleServerFile();
        requireSuccess(profileStore.loadActiveProfile());
        // As if it stopped between the two files.
        Files.delete(configDirectory.resolve("host.json"));

        assertEquals(SINGLE_SERVER_SETTINGS, requireSuccess(profileStore.loadActiveProfile()).settings());
        assertTrue(Files.isRegularFile(configDirectory.resolve("host.json")));
        assertEquals(1, requireSuccess(profileStore.listProfiles()).size());
    }

    @Test
    void afterTheConversionServerJsonIsNoLongerRead() throws IOException {
        writeSingleServerFile();
        requireSuccess(profileStore.loadActiveProfile());
        Files.writeString(configDirectory.resolve("server.json"), "{ oops");

        assertEquals(SINGLE_SERVER_SETTINGS, requireSuccess(profileStore.loadActiveProfile()).settings());
    }

    @Test
    void aBrokenServerJsonConvertsNothing() throws IOException {
        Files.writeString(configDirectory.resolve("server.json"), "{ oops");

        final OperationResult<ServerProfile> loadResult = profileStore.loadActiveProfile();

        assertTrue(loadResult.isFailure());
        assertTrue(loadResult.getError().getErrorMessage().contains("server.json"));
        assertFalse(Files.exists(configDirectory.resolve("host.json")));
        assertFalse(Files.exists(configDirectory.resolve("profiles")));
    }

    @Test
    void anotherServerCopiesWhoCanJoinAndGetsItsOwnWorld() throws IOException {
        writeSingleServerFile();

        final ServerProfile secondProfile = requireSuccess(createProfile("  Second world "));

        assertEquals("second-world", secondProfile.id());
        assertEquals("Second world", secondProfile.name());
        assertEquals(dataDirectory.resolve("servers/second-world/data"),
                profileStore.getHostPaths(secondProfile).serverWorldDirectory());
        final ServerSettings settings = secondProfile.settings();
        assertEquals(SINGLE_SERVER_SETTINGS.whitelistedPlayers(), settings.whitelistedPlayers());
        assertEquals(SINGLE_SERVER_SETTINGS.operators(), settings.operators());
        assertEquals(SINGLE_SERVER_SETTINGS.tunnelAddresses(), settings.tunnelAddresses());
        assertEquals(25570, settings.gamePort());
        assertEquals("Second world", settings.motd());
        assertEquals(Optional.empty(), settings.memoryGigabytes());
        assertEquals(FIRST_ID, requireSuccess(profileStore.readActiveProfileId()), "adding one doesn't switch");
        assertEquals(secondProfile, requireSuccess(profileStore.findProfile("SECOND WORLD")));
        assertEquals(secondProfile, requireSuccess(profileStore.findProfile("second-world")));
    }

    @Test
    void savingOneServerLeavesTheOtherAloneExceptForWhatTheyShare() throws IOException {
        writeSingleServerFile();
        final ServerProfile secondProfile = requireSuccess(createProfile("Second world"));
        requireSuccess(profileStore.saveActiveProfile(secondProfile));
        final ServerSettings changedSettings = new ServerSettings(
                Optional.empty(), Optional.of(6), WorldType.NORMAL, 25599, 24499, "Changed",
                List.of("PlayerThree"), List.of(), Optional.of("easy"), Optional.of(12), TunnelAddresses.none());

        requireSuccess(profileStore.saveActiveSettings(changedSettings));

        assertEquals(changedSettings, requireSuccess(profileStore.findProfile("Second world")).settings());
        final ServerSettings firstSettings = requireSuccess(profileStore.findProfile(FIRST_ID)).settings();
        assertEquals(SINGLE_SERVER_SETTINGS.whitelistedPlayers(), firstSettings.whitelistedPlayers());
        assertEquals(SINGLE_SERVER_SETTINGS.motd(), firstSettings.motd());
        assertEquals(25599, firstSettings.gamePort());
        assertEquals(TunnelAddresses.none(), firstSettings.tunnelAddresses());
    }

    @Test
    void unusableNamesAreRefused() throws IOException {
        writeSingleServerFile();
        requireSuccess(createProfile("Second world"));

        for (final String badName : List.of("", "  ", "second WORLD", "two\nlines", "x".repeat(61))) {
            final OperationResult<ServerProfile> createResult = createProfile(badName);
            assertTrue(createResult.isFailure(), badName);
            assertEquals("That name can't be used", createResult.getError().getErrorTitle());
        }
        assertEquals(2, requireSuccess(profileStore.listProfiles()).size());
    }

    @Test
    void aNewServerNeverOpensAWorldLeftBehind() throws IOException {
        writeSingleServerFile();
        Files.createDirectories(dataDirectory.resolve("servers/second-world/data/world"));

        assertEquals("second-world-2", requireSuccess(createProfile("Second world")).id());
        assertEquals("second-world-3", requireSuccess(createProfile("Second: world!")).id());
    }

    @Test
    void renamingKeepsTheFoldersAndRefusesAnotherServersName() throws IOException {
        writeSingleServerFile();
        final ServerProfile secondProfile = requireSuccess(createProfile("Second world"));

        final ServerProfile renamedProfile =
                requireSuccess(profileStore.renameProfile("second-world", " SECOND World "));

        assertEquals("SECOND World", renamedProfile.name());
        assertEquals(secondProfile.withName("SECOND World"),
                requireSuccess(profileStore.loadProfileById("second-world")));
        assertTrue(profileStore.renameProfile(FIRST_ID, "second world").isFailure());
        assertTrue(profileStore.renameProfile("../profiles/second-world", "Other").isFailure());
    }

    @Test
    void aSuggestedNameIsAlwaysFree() throws IOException {
        writeSingleServerFile();
        assertEquals("Second world", profileStore.suggestName("Second world"));
        requireSuccess(createProfile("Second world"));
        assertEquals("Second world 2", profileStore.suggestName("Second world"));
        requireSuccess(createProfile("second world 2"));
        assertEquals("Second world 3", profileStore.suggestName("Second world"));
        requireSuccess(createProfile(profileStore.suggestName("x".repeat(80))));
    }

    @Test
    void onlyAnInactiveServerCanBeForgottenAndItsWorldStays() throws IOException {
        writeSingleServerFile();
        final ServerProfile secondProfile = requireSuccess(createProfile("Second world"));
        final Path worldFile = dataDirectory.resolve("servers/second-world/data/world/level.dat");
        Files.createDirectories(worldFile.getParent());
        Files.writeString(worldFile, "world");

        assertTrue(profileStore.deleteProfile(FIRST_ID).isFailure());
        assertTrue(profileStore.deleteProfile("..").isFailure());
        requireSuccess(profileStore.deleteProfile("second-world"));

        assertEquals(List.of(FIRST_ID),
                requireSuccess(profileStore.listProfiles()).stream().map(ProfileEntry::id).toList());
        assertFalse(Files.exists(getProfileFile("second-world").getParent()));
        assertTrue(Files.exists(worldFile));
        assertEquals(dataDirectory.resolve("servers/second-world"), profileStore.getServerFolder(secondProfile));
    }

    @Test
    void anyNameGivesAFolderNameEveryOsAccepts() {
        assertEquals("ambient-odyssey", ProfileStoreService.createIdFromName("Ambient Odyssey!"));
        assertEquals("cafe-3", ProfileStoreService.createIdFromName("  Café  #3"));
        assertEquals("server", ProfileStoreService.createIdFromName("../.."));
        assertEquals("server", ProfileStoreService.createIdFromName("\u4e16\u754c"));
        assertEquals("con-server", ProfileStoreService.createIdFromName("CON"));
        assertEquals("a".repeat(39), ProfileStoreService.createIdFromName("a".repeat(39) + " long name"));
    }

    @Test
    void aBrokenServerIsListedWithTheReasonAndTheOthersStillWork() throws IOException {
        writeSingleServerFile();
        requireSuccess(createProfile("Second world"));
        Files.writeString(getProfileFile(FIRST_ID), "{ oops");

        final List<ProfileEntry> entries = requireSuccess(profileStore.listProfiles());

        assertEquals(List.of("second-world", FIRST_ID), entries.stream().map(ProfileEntry::id).toList());
        assertTrue(entries.getFirst().profileResult().isSuccess());
        assertTrue(entries.getLast().isActive());
        assertTrue(entries.getLast().profileResult().isFailure());
        final OperationResult<Void> saveResult = profileStore.saveActiveSettings(ServerSettings.defaultSettings());
        assertTrue(saveResult.isFailure(), "a broken file isn't overwritten");
        assertEquals("{ oops", Files.readString(getProfileFile(FIRST_ID)));
    }

    @Test
    void aMissingActiveServerIsAReadableErrorAndStaysInTheList() throws IOException {
        writeSingleServerFile();
        requireSuccess(createProfile("Second world"));
        Files.delete(getProfileFile(FIRST_ID));

        final OperationResult<ServerProfile> loadResult = profileStore.loadActiveProfile();

        assertTrue(loadResult.isFailure());
        assertEquals("A server's settings are missing", loadResult.getError().getErrorTitle());
        assertEquals(2, requireSuccess(profileStore.listProfiles()).size());
    }

    @Test
    void aWorldFolderOutsideServerCraftsOwnIsRefused() throws IOException {
        writeSingleServerFile();
        requireSuccess(profileStore.loadActiveProfile());
        final String profileText = Files.readString(getProfileFile(FIRST_ID));
        for (final String badFolder : List.of("../elsewhere", "/etc", "servers/second-world/data")) {
            Files.writeString(getProfileFile(FIRST_ID),
                    profileText.replace("\"worldFolder\": \"data\"", "\"worldFolder\": \"" + badFolder + "\""));

            final OperationResult<ServerProfile> loadResult = profileStore.loadActiveProfile();

            assertTrue(loadResult.isFailure(), badFolder);
            assertTrue(loadResult.getError().getErrorMessage().contains("worldFolder"));
        }
    }

    @Test
    void anActiveProfileThatIsNotAFolderNameIsRefused() throws IOException {
        Files.writeString(configDirectory.resolve("host.json"), "{\"activeProfile\": \"../../elsewhere\"}");

        final OperationResult<ServerProfile> loadResult = profileStore.loadActiveProfile();

        assertTrue(loadResult.isFailure());
        assertTrue(loadResult.getError().getErrorMessage().contains("activeProfile"));
    }

    @Test
    void thePackIsStoredWithTheServerAndReadBackTheSame() throws IOException {
        writeSingleServerFile();
        requireSuccess(profileStore.saveActiveServer(SINGLE_SERVER_SETTINGS, BUILT_IN_PACK));

        assertEquals(Optional.of(BUILT_IN_PACK), requireSuccess(profileStore.loadActiveProfile()).pack());

        final String profileText = Files.readString(getProfileFile(FIRST_ID));
        Files.writeString(getProfileFile(FIRST_ID), profileText.replace("\"javaVersion\": 17", "\"javaVersion\": \"x\""));
        final OperationResult<ServerProfile> brokenResult = profileStore.loadActiveProfile();
        assertTrue(brokenResult.isFailure());
        assertTrue(brokenResult.getError().getErrorMessage().contains("pack"), brokenResult.getError().toString());
    }

    @Test
    void theFirstServerEverSavedIsNamedAfterItsPack() {
        final PackDefinition builtIn = BUILT_IN_PACK.definition();
        final ResolvedPack otherPack = new ResolvedPack(new PackDefinition(
                1, 2, builtIn.serverFiles(), "Ambient Odyssey", "1.8.1", "1.21.1", ModLoader.NEOFORGE, "21.1.268", 21,
                List.of(), List.of(), builtIn.memoryGuidance(), false), List.of(), List.of());

        requireSuccess(profileStore.saveActiveServer(ServerSettings.defaultSettings(), otherPack));

        final ServerProfile profile = requireSuccess(profileStore.loadActiveProfile());
        assertEquals("ambient-odyssey", profile.id());
        assertEquals("Ambient Odyssey", profile.name());
        assertEquals("data", profile.worldFolder());
        assertEquals(Optional.of(otherPack), profile.pack());
    }
}
