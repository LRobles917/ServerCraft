package io.github.lrobles917.servercraft.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ModClassificationService}: the five mods added on top of the pack get their
 * sides from the built-in list, the owner's override wins mod by mod, and an unknown
 * mod is reported instead of guessed.
 */
class ModClassificationServiceTest {

    private static final ModReference CARRY_ON = new ModReference(274259, 5141758, "Carry On");
    private static final ModReference ARMOR_AUTO_SWAP = new ModReference(1023364, 5766975, "Armor Auto Swap");
    private static final ModReference AUTOMATIC_TOOL_SWAP = new ModReference(361977, 3893860, "Automatic Tool Swap");
    private static final ModReference JJELYTRA_SWAP = new ModReference(817461, 4391121, "JJElytraSwap");
    private static final ModReference SOLAS_SHADER = new ModReference(678384, 9404497, "Solas Shader");

    @Test
    void theFiveAddedModsClassifyFromTheBuiltInList() {
        final OperationResult<ModClassification> classificationResult = new ModClassificationService()
                .classifyAll(List.of(CARRY_ON, ARMOR_AUTO_SWAP, AUTOMATIC_TOOL_SWAP, JJELYTRA_SWAP, SOLAS_SHADER));

        assertTrue(classificationResult.isSuccess());
        final ModClassification classification = classificationResult.getValue();
        assertEquals(List.of(CARRY_ON, ARMOR_AUTO_SWAP), classification.getModsForSide(ModSide.BOTH));
        assertEquals(List.of(AUTOMATIC_TOOL_SWAP, JJELYTRA_SWAP), classification.getModsForSide(ModSide.CLIENT));
        assertEquals(List.of(SOLAS_SHADER), classification.getModsForSide(ModSide.SHADERPACK));
        assertEquals(List.of(), classification.getModsForSide(ModSide.SERVER));
        assertEquals(List.of(), classification.unknownMods());
    }

    @Test
    void theOwnerOverrideWinsModByMod(@TempDir final Path configDirectory) throws IOException {
        final Path overrideFile = configDirectory.resolve("mod-sides.json");
        Files.writeString(overrideFile, "{\"274259\": \"client\", \"999999\": \"both\"}");

        final OperationResult<ModClassification> classificationResult =
                new ModClassificationService(Optional.of(overrideFile))
                        .classifyAll(List.of(CARRY_ON, SOLAS_SHADER));

        assertTrue(classificationResult.isSuccess());
        final ModClassification classification = classificationResult.getValue();
        assertEquals(List.of(CARRY_ON), classification.getModsForSide(ModSide.CLIENT));
        assertEquals(List.of(), classification.getModsForSide(ModSide.BOTH));
        assertEquals(List.of(SOLAS_SHADER), classification.getModsForSide(ModSide.SHADERPACK));
    }

    @Test
    void anUnknownModIsReportedNotGuessed() {
        final ModReference mysteryMod = new ModReference(999999, 1, "Mystery Mod");

        final OperationResult<ModClassification> classificationResult =
                new ModClassificationService().classifyAll(List.of(CARRY_ON, mysteryMod));

        assertTrue(classificationResult.isSuccess());
        final ModClassification classification = classificationResult.getValue();
        assertEquals(List.of(mysteryMod), classification.unknownMods());
        assertEquals(List.of(CARRY_ON), classification.getModsForSide(ModSide.BOTH));
    }

    @Test
    void aMissingOverrideFileIsFine(@TempDir final Path configDirectory) {
        final OperationResult<ModClassification> classificationResult =
                new ModClassificationService(Optional.of(configDirectory.resolve("mod-sides.json")))
                        .classifyAll(List.of(CARRY_ON));

        assertTrue(classificationResult.isSuccess());
        assertEquals(List.of(CARRY_ON), classificationResult.getValue().getModsForSide(ModSide.BOTH));
    }

    @Test
    void aCorruptOverrideFileIsAReadableError(@TempDir final Path configDirectory) throws IOException {
        final Path overrideFile = configDirectory.resolve("mod-sides.json");
        Files.writeString(overrideFile, "{\"274259\": \"client\"");

        final OperationResult<ModClassification> classificationResult =
                new ModClassificationService(Optional.of(overrideFile))
                        .classifyAll(List.of(CARRY_ON));

        assertTrue(classificationResult.isFailure());
        assertEquals("Mod side list is corrupt", classificationResult.getError().getErrorTitle());
    }

    @Test
    void theModsReportedFromWindowsStayOffTheServer() {
        final ModReference enchantmentDescriptions = new ModReference(250419, 5015016, "Enchantment Descriptions");
        final ModReference e4mc = new ModReference(849519, 9030240, "e4mc");
        final ModReference photonShader = new ModReference(1312687, 9255112, "Photon Shader");

        final ModClassification classification = new ModClassificationService()
                .classifyAll(List.of(enchantmentDescriptions, e4mc, photonShader)).getValue();

        assertEquals(List.of(enchantmentDescriptions, e4mc), classification.getModsForSide(ModSide.CLIENT));
        assertEquals(List.of(photonShader), classification.getModsForSide(ModSide.SHADERPACK));
        assertEquals(List.of(), classification.unknownMods());
    }

    @Test
    void savedAnswersJoinWhatTheOwnersFileAlreadySays(@TempDir final Path configDirectory) throws IOException {
        final Path ownerFile = configDirectory.resolve("servercraft").resolve("mod-sides.json");
        final ModClassificationService classificationService = new ModClassificationService(Optional.of(ownerFile));

        assertTrue(classificationService.saveOwnerSides(Map.of(111, ModSide.CLIENT)).isSuccess());
        assertTrue(classificationService.saveOwnerSides(Map.of(222, ModSide.BOTH)).isSuccess());

        assertEquals("{\n  \"111\": \"client\",\n  \"222\": \"both\"\n}\n", Files.readString(ownerFile));
    }

    @Test
    void aCorruptOwnersFileIsNeverOverwritten(@TempDir final Path configDirectory) throws IOException {
        final Path ownerFile = configDirectory.resolve("mod-sides.json");
        Files.writeString(ownerFile, "{ not json");

        final OperationResult<Void> saveResult = new ModClassificationService(Optional.of(ownerFile))
                .saveOwnerSides(Map.of(111, ModSide.CLIENT));

        assertTrue(saveResult.isFailure());
        assertTrue(saveResult.getError().getErrorMessage().contains(ownerFile.toString()));
        assertEquals("{ not json", Files.readString(ownerFile));
    }

    @Test
    void anUnknownSideWordIsAReadableError(@TempDir final Path configDirectory) throws IOException {
        final Path overrideFile = configDirectory.resolve("mod-sides.json");
        Files.writeString(overrideFile, "{\"274259\": \"everywhere\"}");

        final OperationResult<ModClassification> classificationResult =
                new ModClassificationService(Optional.of(overrideFile))
                        .classifyAll(List.of(CARRY_ON));

        assertTrue(classificationResult.isFailure());
        assertTrue(classificationResult.getError().getErrorMessage().contains("unknown side"));
    }
}
