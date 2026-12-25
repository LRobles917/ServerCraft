package io.github.lrobles917.servercraft.screens.setup;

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
import io.github.lrobles917.servercraft.instance.InstanceFinderService;
import io.github.lrobles917.servercraft.instance.InstanceFixtures;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ServerFiles;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.TunnelAddresses;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link SetupService}: saving writes the server's settings, .env once, and the generated
 * compose.yaml; an unknown added mod blocks the save with the owner asked, not a
 * guess.
 */
class SetupServiceTest {

    private static AppPathsService appPathsAt(final Path homeDirectory, final Path configDirectory,
            final Path dataDirectory, final Path cacheDirectory) {
        return new AppPathsService(
                Map.ofEntries(
                        Map.entry("HOME", homeDirectory.toString()),
                        Map.entry("XDG_CONFIG_HOME", configDirectory.toString()),
                        Map.entry("XDG_DATA_HOME", dataDirectory.toString()),
                        Map.entry("XDG_CACHE_HOME", cacheDirectory.toString()),
                        Map.entry("XDG_STATE_HOME", homeDirectory.resolve("state").toString())),
                "Linux", homeDirectory);
    }

    private static ServerSettings settingsWith(final Optional<Path> instanceDirectory) {
        return new ServerSettings(
                instanceDirectory, Optional.empty(), WorldType.SKY_VAULTS, 25565, 24454,
                "Our vault server", List.of("SneakyHelix"), List.of("SneakyHelix"), Optional.of("normal"), Optional.of(10));
    }

    @Test
    void savingWritesTheSettingsTheEnvFileAndTheCompose(@TempDir final Path homeDirectory,
            @TempDir final Path configDirectory, @TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) {
        final AppPathsService appPaths =
                appPathsAt(homeDirectory, configDirectory, dataDirectory, cacheDirectory);

        final OperationResult<String> saveResult =
                new SetupService(appPaths, true, SetupTarget.firstServer())
                        .saveSetup(settingsWith(Optional.empty()), "test-key");

        assertTrue(saveResult.isSuccess(), () -> saveResult.isFailure()
                ? saveResult.getError().toString() : "unexpected failure");
        assertTrue(saveResult.getValue().startsWith("Saved: Vault Hunters"));
        assertTrue(Files.isRegularFile(configDirectory.resolve("servercraft/host.json")));
        assertTrue(Files.isRegularFile(configDirectory.resolve(
                "servercraft/profiles/vault-hunters-third-edition-remastered/profile.json")));
        assertTrue(Files.isRegularFile(dataDirectory.resolve("servercraft/.env")));
        assertTrue(Files.isRegularFile(dataDirectory.resolve("servercraft/compose.yaml")));
        final String envContent = read(dataDirectory.resolve("servercraft/.env"));
        assertTrue(envContent.contains("CF_API_KEY='test-key'"));
        final String composeContent = read(dataDirectory.resolve("servercraft/compose.yaml"));
        assertTrue(composeContent.contains("LEVEL_TYPE: the_vault:sky_vaults"));
        assertTrue(composeContent.contains(":Z"));
    }

    @Test
    void aSecondSaveKeepsTheStoredKey(@TempDir final Path homeDirectory,
            @TempDir final Path configDirectory, @TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) throws IOException {
        final AppPathsService appPaths =
                appPathsAt(homeDirectory, configDirectory, dataDirectory, cacheDirectory);
        final SetupService setupService = new SetupService(appPaths, true, SetupTarget.firstServer());
        assertTrue(setupService.saveSetup(settingsWith(Optional.empty()), "first-key").isSuccess());

        final OperationResult<String> secondSave =
                setupService.saveSetup(settingsWith(Optional.empty()), "");

        assertTrue(secondSave.isSuccess(), () -> secondSave.isFailure()
                ? secondSave.getError().toString() : "unexpected failure");
        assertTrue(read(dataDirectory.resolve("servercraft/.env")).contains("CF_API_KEY='first-key'"));
    }

    @Test
    void noKeyAnywhereIsAReadableError(@TempDir final Path homeDirectory,
            @TempDir final Path configDirectory, @TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) {
        final AppPathsService appPaths =
                appPathsAt(homeDirectory, configDirectory, dataDirectory, cacheDirectory);

        final OperationResult<String> saveResult =
                new SetupService(appPaths, true, SetupTarget.firstServer())
                        .saveSetup(settingsWith(Optional.empty()), "");

        assertTrue(saveResult.isFailure());
        assertEquals("No CurseForge API key", saveResult.getError().getErrorTitle());
    }

    @Test
    void anUnknownAddedModBlocksTheSaveWithTheOwnerAsked(
            @TempDir final Path homeDirectory, @TempDir final Path configDirectory,
            @TempDir final Path dataDirectory, @TempDir final Path cacheDirectory,
            @TempDir final Path instanceDirectory) throws IOException {
        writeInstance(instanceDirectory, """
                { "addonID": 274259, "name": "Carry On", "installedFile": { "id": 5141758 } },
                { "addonID": 999999, "name": "Mystery Mod", "installedFile": { "id": 111 } }
                """);
        final AppPathsService appPaths =
                appPathsAt(homeDirectory, configDirectory, dataDirectory, cacheDirectory);

        final OperationResult<String> saveResult = new SetupService(appPaths, true, SetupTarget.firstServer())
                .saveSetup(settingsWith(Optional.of(instanceDirectory)), "test-key");

        assertTrue(saveResult.isFailure());
        assertEquals("Mods need sorting", saveResult.getError().getErrorTitle());
        assertTrue(saveResult.getError().getErrorMessage().contains("Mystery Mod"));
        assertFalse(Files.exists(configDirectory.resolve("servercraft/host.json")),
                "a refused save changes nothing");
    }

    @Test
    void answeringAboutAnUnknownModLetsTheSaveThroughAndIsRemembered(
            @TempDir final Path homeDirectory, @TempDir final Path configDirectory,
            @TempDir final Path dataDirectory, @TempDir final Path cacheDirectory,
            @TempDir final Path instanceDirectory) throws IOException {
        writeInstance(instanceDirectory, """
                { "addonID": 888888, "name": "Pretty Tooltips", "installedFile": { "id": 110 } },
                { "addonID": 999999, "name": "Mystery Mod", "installedFile": { "id": 111 } }
                """);
        final AppPathsService appPaths =
                appPathsAt(homeDirectory, configDirectory, dataDirectory, cacheDirectory);
        final SetupService setupService = new SetupService(appPaths, true, SetupTarget.firstServer());
        assertEquals(List.of("Mystery Mod", "Pretty Tooltips"),
                setupService.findModsToReview(Optional.of(instanceDirectory)).getValue().suggestions().stream()
                        .map(suggestion -> suggestion.mod().displayName()).toList());

        assertTrue(setupService.saveModSides(Map.of(888888, ModSide.CLIENT, 999999, ModSide.BOTH)).isSuccess());

        final OperationResult<String> saveResult =
                setupService.saveSetup(settingsWith(Optional.of(instanceDirectory)), "test-key");
        assertTrue(saveResult.isSuccess(), () -> saveResult.getError().toString());
        final String composeContent = read(dataDirectory.resolve("servercraft/compose.yaml"));
        assertTrue(composeContent.contains("999999:111"), composeContent);
        assertFalse(composeContent.contains("888888"), composeContent);
        // What Start and --headless up use: the same folder, a new service.
        assertEquals(List.of(), PackResolutionService.createForConfigDirectory(appPaths.getConfigDirectory())
                .resolvePack(Optional.of(instanceDirectory)).getValue().unknownMods());
    }

    @Test
    void invalidSettingsAreRefused(@TempDir final Path homeDirectory,
            @TempDir final Path configDirectory, @TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) {
        final AppPathsService appPaths =
                appPathsAt(homeDirectory, configDirectory, dataDirectory, cacheDirectory);
        final ServerSettings samePortTwice = new ServerSettings(
                Optional.empty(), Optional.empty(), WorldType.SKY_VAULTS, 25565, 25565,
                "broken", List.of(), List.of(), Optional.of("normal"), Optional.of(10));

        final OperationResult<String> saveResult =
                new SetupService(appPaths, true, SetupTarget.firstServer())
                        .saveSetup(samePortTwice, "test-key");

        assertTrue(saveResult.isFailure());
        assertEquals("Settings are not valid", saveResult.getError().getErrorTitle());
    }

    @Test
    void checkingAnInstanceNamesThePackAndTheModsTheServerGets(
            @TempDir final Path homeDirectory, @TempDir final Path instanceDirectory) throws IOException {
        writeInstance(instanceDirectory, """
                { "addonID": 274259, "name": "Carry On", "installedFile": { "id": 5141758 } },
                { "addonID": 361977, "name": "Automatic Tool Swap", "installedFile": { "id": 1 } },
                { "addonID": 581495, "name": "JJElytraSwap", "installedFile": { "id": 2 } }
                """);

        final OperationResult<PackCheck> checkResult = new SetupService(
                appPathsAt(homeDirectory, homeDirectory, homeDirectory, homeDirectory), true,
                SetupTarget.firstServer())
                .checkPack(Optional.of(instanceDirectory));

        assertTrue(checkResult.isSuccess(), () -> checkResult.isFailure()
                ? checkResult.getError().toString() : "unexpected failure");
        assertEquals("Found Vault Hunters Third Edition Remastered 4.0.3"
                + " \u00b7 the server also installs Carry On"
                + " \u00b7 2 client-only mods left out", checkResult.getValue().summary());
    }

    @Test
    void checkingAFolderWithoutAnInstanceSaysSo(
            @TempDir final Path homeDirectory, @TempDir final Path emptyDirectory) {
        final OperationResult<PackCheck> checkResult = new SetupService(
                appPathsAt(homeDirectory, homeDirectory, homeDirectory, homeDirectory), true,
                SetupTarget.firstServer())
                .checkPack(Optional.of(emptyDirectory));

        assertTrue(checkResult.isFailure());
        assertEquals("CurseForge instance could not be read", checkResult.getError().getErrorTitle());
    }

    @Test
    void checkingAnInstanceWithAnUnknownModSaysThatSavingAsks(
            @TempDir final Path homeDirectory, @TempDir final Path instanceDirectory) throws IOException {
        writeInstance(instanceDirectory, """
                { "addonID": 999999, "name": "Mystery Mod", "installedFile": { "id": 111 } }
                """);

        final OperationResult<PackCheck> checkResult = new SetupService(
                appPathsAt(homeDirectory, homeDirectory, homeDirectory, homeDirectory), true,
                SetupTarget.firstServer())
                .checkPack(Optional.of(instanceDirectory));

        assertTrue(checkResult.isSuccess());
        assertEquals("Found Vault Hunters Third Edition Remastered 4.0.3"
                + " \u00b7 saving asks you about Mystery Mod", checkResult.getValue().summary());
    }

    private static void writeInstance(final Path instanceDirectory, final String addonsJson)
            throws IOException {
        Files.writeString(instanceDirectory.resolve("minecraftinstance.json"), """
                {
                  "projectID": 1503412,
                  "fileID": 10203019,
                  "baseModLoader": { "forgeVersion": "40.3.11", "minecraftVersion": "1.18.2" },
                  "installedModpack": {
                    "installedFile": { "id": 10203019, "alternateFileId": 10203038 }
                  },
                  "installedAddons": [
                """ + addonsJson + """
                  ]
                }
                """);
        Files.writeString(instanceDirectory.resolve("manifest.json"), """
                { "name": "Vault Hunters Third Edition Remastered", "version": "4.0.3",
                  "minecraft": { "version": "1.18.2", "modLoaders": [ { "id": "forge-40.3.11", "primary": true } ] },
                  "files": [ ] }
                """);
    }

    @Test
    void aPlayitKeyTurnsTheTunnelOnAndRemovingItTurnsItOff(@TempDir final Path homeDirectory,
            @TempDir final Path configDirectory, @TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) {
        final AppPathsService appPaths =
                appPathsAt(homeDirectory, configDirectory, dataDirectory, cacheDirectory);
        final SetupService setupService = new SetupService(appPaths, true, SetupTarget.firstServer());
        final ServerSettings settings = settingsWith(Optional.empty());
        final ServerSettings tunnelSettings = new ServerSettings(
                settings.instanceDirectory(), settings.memoryGigabytes(), settings.worldType(), settings.gamePort(),
                settings.voicePort(), settings.motd(), settings.whitelistedPlayers(), settings.operators(),
                settings.difficulty(), settings.viewDistance(),
                new TunnelAddresses(Optional.of("edu-cgi.tun.ply.gg"), Optional.of("edu-imported.tun.ply.gg:49253")));
        final Path keyFile = dataDirectory.resolve("servercraft/playit-secret-key");

        final OperationResult<String> tunnelOnSave =
                setupService.saveSetup("", tunnelSettings, "test-key", "0123456789abcdef".repeat(4), false);

        assertTrue(tunnelOnSave.isSuccess(), () -> tunnelOnSave.getError().toString());
        assertTrue(tunnelOnSave.getValue().endsWith(" Friends join at edu-cgi.tun.ply.gg once the server runs."));
        assertTrue(setupService.isPlayitKeyStored());
        assertTrue(read(dataDirectory.resolve("servercraft/compose.yaml")).contains("  playit:\n"));
        assertFalse(read(dataDirectory.resolve("servercraft/.env")).contains("0123456789abcdef"),
                "the playit key never goes into .env");

        final OperationResult<String> keepSave = setupService.saveSetup("", tunnelSettings, "", "", false);
        assertTrue(keepSave.isSuccess());
        assertTrue(Files.isRegularFile(keyFile), "a blank key field keeps the stored key");

        final OperationResult<String> tunnelOffSave = setupService.saveSetup("", tunnelSettings, "", "", true);
        assertTrue(tunnelOffSave.isSuccess());
        assertFalse(Files.exists(keyFile));
        assertFalse(read(dataDirectory.resolve("servercraft/compose.yaml")).contains("playit"));
    }

    @Test
    void aWrongPlayitKeyBlocksTheSave(@TempDir final Path homeDirectory,
            @TempDir final Path configDirectory, @TempDir final Path dataDirectory,
            @TempDir final Path cacheDirectory) {
        final AppPathsService appPaths =
                appPathsAt(homeDirectory, configDirectory, dataDirectory, cacheDirectory);

        final OperationResult<String> saveResult = new SetupService(appPaths, true, SetupTarget.firstServer())
                .saveSetup("", settingsWith(Optional.empty()), "test-key", "SECRET_KEY=abc", false);

        assertTrue(saveResult.isFailure());
        assertEquals("That is not a playit.gg secret key", saveResult.getError().getErrorTitle());
        assertFalse(Files.exists(dataDirectory.resolve("servercraft/playit-secret-key")));
    }

    /** A saved server on the built-in pack, and an instance of another pack next to it. */
    private static AppPathsService saveBuiltInServer(final Path homeDirectory) throws IOException {
        final AppPathsService appPaths = appPathsAt(homeDirectory, homeDirectory.resolve("config"),
                homeDirectory.resolve("data"), homeDirectory.resolve("cache"));
        assertTrue(new SetupService(appPaths, true, SetupTarget.firstServer())
                .saveSetup(settingsWith(Optional.empty()), "test-key").isSuccess());
        InstanceFixtures.writeOtherPack(homeDirectory.resolve("Odyssey"), "");
        return appPaths;
    }

    /** With an answer for the Java version, so no test asks Mojang. */
    private static SetupService setupServiceAt(final AppPathsService appPaths) {
        return setupServiceAt(appPaths, SetupTarget.firstServer());
    }

    private static SetupService setupServiceAt(final AppPathsService appPaths, final SetupTarget target) {
        final ModClassificationService classification = new ModClassificationService(Optional.of(
                appPaths.getConfigDirectory().resolve(ModClassificationService.OWNER_SIDES_FILE_NAME)));
        return new SetupService(appPaths, true, target, new InstanceFinderService(
                appPaths.getConfigDirectory().resolve("none.json"), List.of()),
                classification,
                new PackResolutionService(classification, minecraftVersion -> OperationResult.success(21)));
    }

    @Test
    void aServerWithoutAWorldCanGetAnotherPackWithThePacksOwnRules(@TempDir final Path homeDirectory)
            throws IOException {
        final AppPathsService appPaths = saveBuiltInServer(homeDirectory);
        final SetupService setupService = setupServiceAt(appPaths);
        final Optional<Path> instanceDirectory = Optional.of(homeDirectory.resolve("Odyssey"));
        assertEquals("Found Ambient Odyssey 1.8.1 \u00b7 no mods added on top of the pack",
                setupService.checkPack(instanceDirectory).getValue().summary());

        final OperationResult<String> saveResult = setupService.saveSetup(new ServerSettings(
                instanceDirectory, Optional.of(8), WorldType.FROM_PACK, 25565, 24454, "",
                List.of("SneakyHelix"), List.of(), Optional.of("normal"), Optional.of(10)), "");

        assertTrue(saveResult.isSuccess(), () -> saveResult.getError().toString());
        final ServerProfile server = setupService.loadServer().getValue();
        assertEquals("Ambient Odyssey", server.getPackDefinition().packName());
        assertEquals("An Ambient Odyssey server", server.settings().motd());
        assertEquals(Optional.empty(), server.settings().difficulty());
        assertEquals(Optional.empty(), server.settings().viewDistance());
        final String composeContent = read(appPaths.getDataDirectory().resolve("compose.yaml"));
        assertTrue(composeContent.contains("TYPE: NEOFORGE"), composeContent);
        assertFalse(composeContent.contains("DIFFICULTY"), composeContent);

        // And back: ServerCraft's own choices for the built-in pack return.
        assertTrue(setupService.saveSetup(settingsWith(Optional.empty()), "").isSuccess());
        assertEquals(Optional.of("normal"), setupService.loadServer().getValue().settings().difficulty());
    }

    @Test
    void aServerWithAWorldKeepsItsPack(@TempDir final Path homeDirectory) throws IOException {
        final AppPathsService appPaths = saveBuiltInServer(homeDirectory);
        final SetupService setupService = setupServiceAt(appPaths);
        Files.createDirectories(appPaths.getDataDirectory().resolve("data/world"));
        final ServerProfile serverBefore = setupService.loadServer().getValue();
        final Optional<Path> instanceDirectory = Optional.of(homeDirectory.resolve("Odyssey"));

        assertEquals("This server already has a pack",
                setupService.checkPack(instanceDirectory).getError().getErrorTitle());
        assertTrue(setupService.saveSetup(settingsWith(instanceDirectory), "").isFailure());
        assertEquals(serverBefore, setupService.loadServer().getValue());

        // An instance of the same version is the same pack, so its added mods can be used.
        final Path sameVersion = Files.createDirectories(homeDirectory.resolve("Vault Hunters"));
        writeInstance(sameVersion, "");
        assertTrue(setupService.saveSetup(settingsWith(Optional.of(sameVersion)), "").isSuccess());
    }

    @Test
    void savingOtherSettingsKeepsTheStoredPackEvenWithoutTheInstance(@TempDir final Path homeDirectory)
            throws IOException {
        final AppPathsService appPaths = saveBuiltInServer(homeDirectory);
        final SetupService setupService = setupServiceAt(appPaths);
        final Path instanceDirectory = homeDirectory.resolve("Odyssey");
        assertTrue(setupService.saveSetup(settingsWith(Optional.of(instanceDirectory)), "").isSuccess());
        final ServerProfile serverBefore = setupService.loadServer().getValue();
        Files.delete(instanceDirectory.resolve("minecraftinstance.json"));
        Files.delete(instanceDirectory.resolve("manifest.json"));
        Files.delete(instanceDirectory);

        assertEquals("Ambient Odyssey 1.8.1 \u00b7 Minecraft 1.21.1 \u00b7 NeoForge",
                setupService.checkPack(Optional.of(instanceDirectory)).getValue().summary());
        assertEquals(new PackChoice(Optional.of(instanceDirectory), "Ambient Odyssey 1.8.1"),
                setupService.getCurrentPackChoice(serverBefore));
        assertEquals(List.of(), setupService.findModsToReview(Optional.of(instanceDirectory)).getValue().suggestions());
        assertTrue(setupService.saveSetup(serverBefore.settings(), "").isSuccess());
        assertEquals(serverBefore, setupService.loadServer().getValue());
    }

    @Test
    void addingAServerLeavesTheActiveOneAndItsComposeFileAlone(@TempDir final Path homeDirectory)
            throws IOException {
        final AppPathsService appPaths = saveBuiltInServer(homeDirectory);
        final Path composeFile = appPaths.getDataDirectory().resolve("compose.yaml");
        final String composeBefore = read(composeFile);
        final ServerProfile activeBefore = setupServiceAt(appPaths).loadServer().getValue();
        final SetupService setupService = setupServiceAt(appPaths, SetupTarget.newServer());
        final ServerSettings draftSettings = setupService.loadServer().getValue().settings();
        assertEquals("Vault Hunters Third Edition Remastered 2", setupService.loadServer().getValue().name());
        assertEquals(List.of("SneakyHelix"), draftSettings.whitelistedPlayers());

        final OperationResult<String> saveResult = setupService.saveSetup("Odyssey nights", new ServerSettings(
                Optional.of(homeDirectory.resolve("Odyssey")), Optional.empty(), WorldType.FROM_PACK, 25565, 24454,
                "", draftSettings.whitelistedPlayers(), List.of(), Optional.empty(), Optional.empty()),
                "", "", false);

        assertTrue(saveResult.isSuccess(), () -> saveResult.getError().toString());
        assertTrue(saveResult.getValue().startsWith("Added Odyssey nights: Ambient Odyssey 1.8.1"),
                saveResult.getValue());
        assertEquals(composeBefore, read(composeFile));
        assertEquals(activeBefore, setupServiceAt(appPaths).loadServer().getValue());

        // Changing the server that isn't active leaves the active one's files alone too.
        final SetupService addedServerSetup = setupServiceAt(appPaths, SetupTarget.existingServer("odyssey-nights"));
        final ServerProfile addedServer = addedServerSetup.loadServer().getValue();
        assertTrue(addedServerSetup.saveSetup(
                "Odyssey days", addedServer.settings().withMotd("Hello"), "", "", false).isSuccess());
        assertEquals("Odyssey days", addedServerSetup.loadServer().getValue().name());
        assertEquals("Hello", addedServerSetup.loadServer().getValue().settings().motd());
        assertEquals(composeBefore, read(composeFile));
        assertEquals(activeBefore, setupServiceAt(appPaths).loadServer().getValue());
    }

    @Test
    void aServerThatCantBeAddedLeavesNothingBehind(@TempDir final Path homeDirectory) throws IOException {
        final AppPathsService appPaths = saveBuiltInServer(homeDirectory);
        final SetupService setupService = setupServiceAt(appPaths, SetupTarget.newServer());
        final Path profilesFolder = appPaths.getConfigDirectory().resolve("profiles");

        final OperationResult<String> takenNameSave = setupService.saveSetup(
                "vault hunters third edition remastered", settingsWith(Optional.empty()), "", "", false);
        Files.delete(appPaths.getDataDirectory().resolve(".env"));
        final OperationResult<String> noKeySave = setupService.saveSetup(
                "Another", settingsWith(Optional.empty()), "", "", false);

        assertEquals("That name can't be used", takenNameSave.getError().getErrorTitle());
        assertEquals("No CurseForge API key", noKeySave.getError().getErrorTitle());
        try (var profileFolders = Files.list(profilesFolder)) {
            assertEquals(1, profileFolders.count());
        }
    }

    private static String read(final Path file) {
        try {
            return Files.readString(file);
        } catch (final IOException readException) {
            throw new IllegalStateException("cannot read " + file, readException);
        }
    }

    @Test
    void anOwnProfileIsOnlyBuiltOnceEveryModIsConfirmed(
            @TempDir final Path homeDirectory, @TempDir final Path configDirectory,
            @TempDir final Path dataDirectory, @TempDir final Path cacheDirectory,
            @TempDir final Path instanceDirectory) throws IOException {
        InstanceFixtures.writeOwnProfile(instanceDirectory);
        final AppPathsService appPaths = appPathsAt(homeDirectory, configDirectory, dataDirectory, cacheDirectory);
        final ModClassificationService modClassificationService =
                ModClassificationService.createForConfigDirectory(appPaths.getConfigDirectory());
        final SetupService setupService = new SetupService(appPaths, true, SetupTarget.firstServer(),
                new InstanceFinderService(homeDirectory.resolve("storage.json"), List.of()), modClassificationService,
                new PackResolutionService(modClassificationService, minecraftVersion -> OperationResult.success(21)));
        final ServerSettings settings = settingsWith(Optional.of(instanceDirectory));

        assertTrue(setupService.checkPack(Optional.of(instanceDirectory)).getValue().summary()
                .contains("4 mods. You put this profile together, so ServerCraft builds its server files."));
        final OperationResult<String> unconfirmedSave =
                setupService.saveSetup("", settings, "test-key", "", false, Map.of(1, ModSide.BOTH));
        assertEquals("Mods need sorting", unconfirmedSave.getError().getErrorTitle());
        assertFalse(Files.exists(appPaths.getDataDirectory().resolve("built-server-files")));
        assertFalse(Files.exists(appPaths.getConfigDirectory().resolve("host.json")));

        final OperationResult<String> saveResult = setupService.saveSetup("", settings, "test-key", "", false,
                Map.of(1, ModSide.BOTH, 2, ModSide.CLIENT, 3, ModSide.BOTH, 4, ModSide.CLIENT));

        assertTrue(saveResult.isSuccess(), () -> saveResult.getError().toString());
        assertTrue(saveResult.getValue().contains("2 mods on the server, 2 left out."), saveResult.getValue());
        final ServerProfile server = setupService.loadServer().getValue();
        final ServerFiles serverFiles = server.pack().orElseThrow().definition().serverFiles();
        assertEquals(2, server.pack().orElseThrow().leftOutMods().size());
        final String composeContent = read(appPaths.getDataDirectory().resolve("compose.yaml"));
        assertTrue(composeContent.contains("/built-server-files/" + serverFiles.sha1().orElseThrow()
                + "/server-files.zip:/packs/server-files.zip:ro,Z"), composeContent);
        assertFalse(composeContent.contains("CURSEFORGE_FILES"), composeContent);
        // Saving other settings later asks nothing and builds nothing.
        assertEquals(List.of(),
                setupService.findModsToReview(Optional.of(instanceDirectory)).getValue().suggestions());
        assertTrue(setupService.saveSetup(settings, "").isSuccess());
        assertEquals(serverFiles, setupService.loadServer().getValue().getPackDefinition().serverFiles());
    }
}
