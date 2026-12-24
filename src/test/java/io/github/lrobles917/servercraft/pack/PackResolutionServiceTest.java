package io.github.lrobles917.servercraft.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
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
}
