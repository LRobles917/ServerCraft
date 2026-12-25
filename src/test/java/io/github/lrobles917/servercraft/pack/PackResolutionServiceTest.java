package io.github.lrobles917.servercraft.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.instance.InstanceFixtures;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link PackResolutionService}: the built-in profile is the answer without an
 * instance; with one, its IDs and versions win and its "both"/"server" mods join the
 * server's install list without duplicates.
 */
class PackResolutionServiceTest {

    private static void copyFixtureTo(
            final String resourceName, final String targetName, final Path directory)
            throws IOException {
        try (InputStream fixtureStream =
                PackResolutionServiceTest.class.getResourceAsStream("/io/github/lrobles917/servercraft/instance/" + resourceName)) {
            assert fixtureStream != null : "fixture missing: " + resourceName;
            Files.copy(fixtureStream, directory.resolve(targetName), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Test
    void withoutAnInstanceTheBuiltInPackIsTheAnswer() {
        final OperationResult<ResolvedPack> packResult =
                new PackResolutionService(new ModClassificationService()).resolvePack(Optional.empty());

        assertTrue(packResult.isSuccess());
        final ResolvedPack pack = packResult.getValue();
        assertEquals(10203038, pack.definition().serverFiles().fileId());
        assertTrue(pack.definition().serverFiles().sha1().isPresent());
        assertEquals(pack.definition().bothSidesMods(), pack.serverMods());
        assertEquals(List.of(), pack.unknownMods());
        assertEquals(
                List.of(
                        new ModReference(274259, 5141758, "Carry On"),
                        new ModReference(1023364, 5766975, "Armor Auto Swap")),
                pack.serverMods());
    }

    @Test
    void anInstanceWinsOnVersionsAndDuplicatesAreNotRepeated(@TempDir final Path instanceDirectory)
            throws IOException {
        copyFixtureTo("minecraftinstance.fixture.json", "minecraftinstance.json", instanceDirectory);
        copyFixtureTo("manifest.fixture.json", "manifest.json", instanceDirectory);

        final OperationResult<ResolvedPack> packResult =
                new PackResolutionService(new ModClassificationService()).resolvePack(Optional.of(instanceDirectory));

        assertTrue(packResult.isSuccess(), () -> packResult.isFailure()
                ? packResult.getError().toString() : "unexpected failure");
        final ResolvedPack pack = packResult.getValue();
        assertEquals(1503412, pack.definition().packProjectId());
        assertEquals(10203019, pack.definition().packFileId());
        assertEquals(10203038, pack.definition().serverFiles().fileId());
        // The instance names the same server-files file, so the built-in SHA-1 carries over.
        assertTrue(pack.definition().serverFiles().sha1().isPresent());
        assertEquals("4.0.3", pack.definition().packVersion());
        // The instance's "both" mods are the same two the pack already ships: no repeats.
        assertEquals(
                List.of(
                        new ModReference(274259, 5141758, "Carry On"),
                        new ModReference(1023364, 5766975, "Armor Auto Swap")),
                pack.serverMods());
    }

    @Test
    void anUnreadableInstanceIsAReadableError(@TempDir final Path emptyDirectory) {
        final OperationResult<ResolvedPack> packResult =
                new PackResolutionService(new ModClassificationService()).resolvePack(Optional.of(emptyDirectory));

        assertTrue(packResult.isFailure());
        assertEquals("CurseForge instance could not be read", packResult.getError().getErrorTitle());
        assertTrue(packResult.getError().getSuggestedAction().contains("built-in pack"));
    }

    private static PackResolutionService resolutionWithJava(final OperationResult<Integer> javaVersion) {
        return new PackResolutionService(new ModClassificationService(), minecraftVersion -> javaVersion);
    }

    @Test
    void aPackServerCraftDoesNotKnowIsResolvedFromItsInstanceAlone(@TempDir final Path instanceDirectory)
            throws IOException {
        InstanceFixtures.writeOtherPack(instanceDirectory, """
                { "addonID": 274259, "name": "Carry On", "installedFile": { "id": 77 } },
                { "addonID": 999999, "name": "Mystery Mod", "installedFile": { "id": 111 } }
                """);

        final ResolvedPack pack = resolutionWithJava(OperationResult.success(21))
                .resolvePack(Optional.of(instanceDirectory)).getValue();

        final PackDefinition definition = pack.definition();
        assertEquals(1728576, definition.packProjectId());
        assertEquals(ServerFiles.createFromFileId(10215995), definition.serverFiles());
        assertEquals(ModLoader.NEOFORGE, definition.modLoader());
        assertEquals(21, definition.javaVersion());
        assertEquals(WorldType.FROM_PACK, definition.getOfferedWorldTypes().getFirst());
        assertEquals(List.of(), definition.bothSidesMods());
        assertFalse(definition.hasVoiceChat());
        assertEquals(List.of(new ModReference(274259, 77, "Carry On")), pack.serverMods());
        assertEquals(List.of(new ModReference(999999, 111, "Mystery Mod")), pack.unknownMods());
    }

    @Test
    void aPackWithoutServerFilesSaysSo(@TempDir final Path instanceDirectory) throws IOException {
        InstanceFixtures.writeOtherPack(instanceDirectory, "");
        final Path instanceFile = instanceDirectory.resolve("minecraftinstance.json");
        Files.writeString(instanceFile, Files.readString(instanceFile)
                .replace("\"serverPackFileId\": 10215995, \"alternateFileId\": 5", "\"serverPackFileId\": 0"));

        final OperationResult<ResolvedPack> packResult =
                resolutionWithJava(OperationResult.success(21)).resolvePack(Optional.of(instanceDirectory));

        assertEquals("No server files for this pack", packResult.getError().getErrorTitle());
        assertTrue(packResult.getError().getErrorMessage().contains("Ambient Odyssey"));
    }

    @Test
    void notKnowingTheJavaVersionIsAReadableError(@TempDir final Path instanceDirectory) throws IOException {
        InstanceFixtures.writeOtherPack(instanceDirectory, "");

        final OperationResult<ResolvedPack> packResult = resolutionWithJava(
                OperationResult.failure(new UserFacingError("No connection", "x", "", "")))
                .resolvePack(Optional.of(instanceDirectory));

        assertEquals("No connection", packResult.getError().getErrorTitle());
    }
}
