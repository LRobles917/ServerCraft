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
import io.github.lrobles917.servercraft.instance.InstanceFixtures;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ProfilePackService}: a server keeps the pack it was set up with, says what changed
 * in its instance, and takes on added mods only when asked.
 */
class ProfilePackServiceTest {

    private static final String CARRY_ON = """
            { "addonID": 274259, "name": "Carry On", "installedFile": { "id": 77 } }""";
    private static final String MYSTERY_MOD = """
            { "addonID": 999999, "name": "Mystery Mod", "installedFile": { "id": 111 } }""";

    @TempDir
    Path homeDirectory;

    private Path instanceDirectory;
    private ProfileStoreService profileStore;
    private ModClassificationService modClassificationService;
    private ProfilePackService profilePackService;

    @BeforeEach
    void setUp() throws IOException {
        instanceDirectory = homeDirectory.resolve("Odyssey");
        InstanceFixtures.writeOtherPack(instanceDirectory, CARRY_ON);
        profileStore = new ProfileStoreService(new AppPathsService(
                Map.of("HOME", homeDirectory.toString(),
                        "XDG_CONFIG_HOME", homeDirectory.resolve("config").toString(),
                        "XDG_DATA_HOME", homeDirectory.resolve("data").toString(),
                        "XDG_CACHE_HOME", homeDirectory.resolve("cache").toString()),
                "Linux", homeDirectory));
        modClassificationService = new ModClassificationService(Optional.of(homeDirectory.resolve("sides.json")));
        profilePackService = new ProfilePackService(profileStore, new PackResolutionService(
                modClassificationService, minecraftVersion -> OperationResult.success(21)));
        // Saved without a pack, like every server before #41.
        assertTrue(profileStore.saveActiveSettings(ServerSettings.defaultSettings().createSettingsForNewServer(
                Optional.of(instanceDirectory), "Our server", WorldType.FROM_PACK)).isSuccess());
    }

    private ServerProfile storePack() {
        final OperationResult<ServerProfile> packResult =
                profileStore.loadActiveProfile().flatMap(profilePackService::ensurePack);
        assertTrue(packResult.isSuccess(), () -> packResult.getError().toString());
        return packResult.getValue();
    }

    @Test
    void anOlderServerGetsItsPackOnceAndThenNeedsNoInstance() throws IOException {
        final ServerProfile server = storePack();

        assertEquals("Ambient Odyssey", server.getPackDefinition().packName());
        assertEquals(server, profileStore.loadActiveProfile().getValue());
        Files.move(instanceDirectory, homeDirectory.resolve("Renamed"));
        assertEquals(server, storePack());
        assertEquals(Optional.empty(), profilePackService.findInstanceChange(server));
    }

    @Test
    void anOlderServerWithUnsortedModsIsNotGuessedAt() throws IOException {
        InstanceFixtures.writeOtherPack(instanceDirectory, MYSTERY_MOD);

        final OperationResult<ServerProfile> packResult =
                profileStore.loadActiveProfile().flatMap(profilePackService::ensurePack);

        assertEquals("Mods need classifying", packResult.getError().getErrorTitle());
        assertEquals(Optional.empty(), profileStore.loadActiveProfile().getValue().pack());
    }

    @Test
    void anUnchangedInstanceIsNoChange() {
        assertEquals(Optional.empty(), profilePackService.findInstanceChange(storePack()));
    }

    @Test
    void addedUpdatedAndRemovedModsAreNamedAndAppliedOnRequest() throws IOException {
        final ServerProfile server = storePack();
        InstanceFixtures.writeOtherPack(instanceDirectory, CARRY_ON.replace("77", "78") + "," + MYSTERY_MOD);

        final InstanceChange change = profilePackService.findInstanceChange(server).orElseThrow();
        assertTrue(change.canApply());
        assertEquals("Mods changed in your CurseForge instance: updated Carry On; new, for you to sort: Mystery Mod.",
                change.describe(server.pack().orElseThrow()));
        assertEquals("Mods need classifying",
                profilePackService.applyInstanceChange(server).getError().getErrorTitle());
        assertEquals(server, profileStore.loadActiveProfile().getValue(), "nothing changes until it is applied");

        assertTrue(modClassificationService.saveOwnerSides(Map.of(999999, ModSide.SERVER)).isSuccess());
        final ServerProfile updatedServer = profilePackService.applyInstanceChange(server).getValue();
        assertEquals(List.of(new ModReference(274259, 78, "Carry On"), new ModReference(999999, 111, "Mystery Mod")),
                updatedServer.pack().orElseThrow().serverMods());
        assertEquals(updatedServer, profileStore.loadActiveProfile().getValue());
        assertEquals(Optional.empty(), profilePackService.findInstanceChange(updatedServer));

        InstanceFixtures.writeOtherPack(instanceDirectory, MYSTERY_MOD);
        assertEquals("Mods changed in your CurseForge instance: removed Carry On.",
                profilePackService.findInstanceChange(updatedServer).orElseThrow()
                        .describe(updatedServer.pack().orElseThrow()));
    }

    @Test
    void anotherVersionOfThePackIsSaidButNeverApplied() throws IOException {
        final ServerProfile server = storePack();
        for (final String fileName : List.of("minecraftinstance.json", "manifest.json")) {
            final Path file = instanceDirectory.resolve(fileName);
            Files.writeString(file, Files.readString(file)
                    .replace("10183703", "10300000").replace("1.8.1", "1.9.0").replace("10215995", "0"));
        }

        final InstanceChange change = profilePackService.findInstanceChange(server).orElseThrow();

        assertFalse(change.canApply());
        assertEquals("Your CurseForge instance is now Ambient Odyssey 1.9.0. This server stays on"
                        + " Ambient Odyssey 1.8.1, so players need that version to join.",
                change.describe(server.pack().orElseThrow()));
        assertTrue(profilePackService.applyInstanceChange(server).isFailure());
        assertEquals(server, profileStore.loadActiveProfile().getValue());
    }
}
