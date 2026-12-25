package io.github.lrobles917.servercraft.instance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.pack.ModLoader;
import io.github.lrobles917.servercraft.pack.ModReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link InstanceReaderService}: against trimmed fixtures copied from the real instance
 * (only the fields the reader reads), so the tests stay small and never touch the real
 * CurseForge folder.
 */
class InstanceReaderServiceTest {

    @TempDir
    Path instanceDirectory;

    @BeforeEach
    void copyFixtures() throws IOException {
        copyFixture("minecraftinstance.fixture.json", "minecraftinstance.json");
        copyFixture("manifest.fixture.json", "manifest.json");
    }

    private void copyFixture(final String resourceName, final String targetName) throws IOException {
        try (InputStream fixtureStream = getClass().getResourceAsStream(resourceName)) {
            assert fixtureStream != null : "fixture missing: " + resourceName;
            Files.copy(fixtureStream, instanceDirectory.resolve(targetName), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Test
    void readsThePackIdsAndVersions() {
        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(instanceDirectory)
                .readInstance();

        assertTrue(instanceResult.isSuccess(), () -> describeFailure(instanceResult));
        final InstanceInfo instance = instanceResult.getValue();
        assertEquals(1503412, instance.packProjectId());
        assertEquals(10203019, instance.packFileId());
        assertEquals(OptionalInt.of(10203038), instance.serverFilesFileId());
        assertEquals("Vault Hunters Third Edition Remastered", instance.packName());
        assertEquals("4.0.3", instance.packVersion());
        assertEquals("1.18.2", instance.minecraftVersion());
        assertEquals(ModLoader.FORGE, instance.modLoader());
        assertEquals("40.3.11", instance.modLoaderVersion());
    }

    @Test
    void theAddedModsAreTheOnesTheManifestDoesNotListWithoutTheShaders() {
        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(instanceDirectory)
                .readInstance();

        assertTrue(instanceResult.isSuccess(), () -> describeFailure(instanceResult));
        final List<ModReference> addedMods = instanceResult.getValue().addedMods();
        assertEquals(
                List.of(
                        new ModReference(274259, 5141758, "Carry On"),
                        new ModReference(361977, 3893860, "Automatic Tool Swap"),
                        new ModReference(817461, 4391121, "JJElytraSwap"),
                        new ModReference(1023364, 5766975, "Armor Auto Swap")),
                addedMods);
    }

    @Test
    void aMissingInstanceFolderIsAReadableError(@TempDir final Path emptyDirectory) {
        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(emptyDirectory)
                .readInstance();

        assertTrue(instanceResult.isFailure());
        assertEquals("CurseForge instance not found", instanceResult.getError().getErrorTitle());
        assertTrue(instanceResult.getError().getSuggestedAction().contains("Instances folder"));
    }

    @Test
    void aCorruptInstanceFileIsAReadableError() throws IOException {
        Files.writeString(instanceDirectory.resolve("minecraftinstance.json"), "{ not json");

        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(instanceDirectory)
                .readInstance();

        assertTrue(instanceResult.isFailure());
        assertEquals("Instance file is corrupt", instanceResult.getError().getErrorTitle());
    }

    @Test
    void aPackWithoutServerFilesIsStillRead() throws IOException {
        final String withoutAlternateFileId = Files.readString(instanceDirectory.resolve("minecraftinstance.json"))
                .replace("\"id\": 10203019,\n      \"alternateFileId\": 10203038", "\"id\": 10203019");
        Files.writeString(instanceDirectory.resolve("minecraftinstance.json"), withoutAlternateFileId);

        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(instanceDirectory)
                .readInstance();

        assertTrue(instanceResult.isSuccess(), () -> describeFailure(instanceResult));
        assertEquals(OptionalInt.empty(), instanceResult.getValue().serverFilesFileId());
    }

    @Test
    void anyPackAndLoaderIsReadAndOnlyEnabledModsCount() throws IOException {
        InstanceFixtures.writeOtherPack(instanceDirectory, """
                { "addonID": 1, "name": "Extra Mod", "categoryClassID": 6, "isEnabled": true, "installedFile": { "id": 10 } },
                { "addonID": 2, "name": "Turned Off", "categoryClassID": 6, "isEnabled": false, "installedFile": { "id": 20 } },
                { "addonID": 3, "name": "Textures", "categoryClassID": 12, "installedFile": { "id": 30 } },
                { "addonID": 416089, "name": "Simple Voice Chat", "categoryClassID": 6, "installedFile": { "id": 40 } }
                """);

        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(instanceDirectory)
                .readInstance();

        assertTrue(instanceResult.isSuccess(), () -> describeFailure(instanceResult));
        final ModReference extraMod = new ModReference(1, 10, "Extra Mod");
        final ModReference voiceChat = new ModReference(416089, 40, "Simple Voice Chat");
        assertEquals(new InstanceInfo(
                instanceDirectory, 1728576, 10183703, OptionalInt.of(10215995), "Ambient Odyssey", "1.8.1", "1.21.1",
                ModLoader.NEOFORGE, "21.1.268", OptionalInt.of(10240), true,
                List.of(extraMod, voiceChat),
                List.of(new InstalledMod(extraMod, "", Optional.empty(), "", Set.of()),
                        new InstalledMod(voiceChat, "", Optional.empty(), "", Set.of()))),
                instanceResult.getValue());
    }

    @Test
    void aProfileTheOwnerPutTogetherKeepsItsManifestInTheInstanceFile(@TempDir final Path ownDirectory)
            throws IOException {
        Files.writeString(ownDirectory.resolve("minecraftinstance.json"), """
                { "name": "My mix", "projectID": 0, "gameVersion": "1.21.1",
                  "baseModLoader": { "type": 4, "forgeVersion": "0.20.1", "minecraftVersion": "1.21.1" },
                  "manifest": { "name": "My mix", "files": [ ] },
                  "installedAddons": [ { "addonID": 1, "name": "Extra Mod", "installedFile": { "id": 10 } } ] }
                """);

        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(ownDirectory).readInstance();

        assertTrue(instanceResult.isSuccess(), () -> describeFailure(instanceResult));
        assertEquals("My mix", instanceResult.getValue().packName());
        assertEquals(0, instanceResult.getValue().packProjectId());
        assertEquals(ModLoader.FABRIC, instanceResult.getValue().modLoader());
        assertEquals(OptionalInt.empty(), instanceResult.getValue().serverFilesFileId());
    }

    @Test
    void aLoaderThatIsNotThePacksIsAReadableError() throws IOException {
        final Path instanceFile = instanceDirectory.resolve("minecraftinstance.json");
        Files.writeString(instanceFile, Files.readString(instanceFile).replace("\"type\": 1", "\"type\": 4"));

        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(instanceDirectory)
                .readInstance();

        assertTrue(instanceResult.isFailure());
        assertTrue(instanceResult.getError().getTechnicalDetail().contains("Fabric"));
        assertTrue(instanceResult.getError().getTechnicalDetail().contains("Forge"));
    }

    @Test
    void theForgeVersionComesFromTheManifestWhenTheLoaderOmitsIt() throws IOException {
        final String withoutLoaderVersions = Files.readString(instanceDirectory.resolve("minecraftinstance.json"))
                .replace("\"forgeVersion\": \"40.3.11\",\n    \"minecraftVersion\": \"1.18.2\"\n", "\"name\": \"forge-40.3.11\"\n");
        Files.writeString(instanceDirectory.resolve("minecraftinstance.json"), withoutLoaderVersions);

        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(instanceDirectory)
                .readInstance();

        assertTrue(instanceResult.isSuccess(), () -> describeFailure(instanceResult));
        assertEquals("40.3.11", instanceResult.getValue().modLoaderVersion());
        assertEquals("1.18.2", instanceResult.getValue().minecraftVersion());
    }

    private static String describeFailure(final OperationResult<InstanceInfo> instanceResult) {
        return instanceResult.isFailure()
                ? instanceResult.getError().toString()
                : "unexpected success";
    }
}
