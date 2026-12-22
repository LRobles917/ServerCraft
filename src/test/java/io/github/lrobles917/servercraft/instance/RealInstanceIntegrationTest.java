package io.github.lrobles917.servercraft.instance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.pack.BuiltInPackProfileService;
import io.github.lrobles917.servercraft.pack.ModClassification;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackProfile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The issue #3 acceptance check, run against the owner's real CurseForge instance when it
 * exists on this machine (it is skipped anywhere else, e.g. on a friend's machine or CI).
 * Override the location with {@code -Dservercraft.instanceDirectory=...}.
 */
class RealInstanceIntegrationTest {

    private static Path getInstanceDirectory() {
        return Path.of(System.getProperty("servercraft.instanceDirectory",
                System.getProperty("user.home")
                        + "/Games/Minecraft_Mods/Instances/Vault Hunters Third Edition - Remastered"));
    }

    /**
     * Reads the real instance: pack 4.0.3 / file 10203019 / server files 10203038 /
     * Forge 40.3.11, and the five added mods sorted by side.
     */
    @Test
    void readsTheRealInstance() {
        final Path instanceDirectory = getInstanceDirectory();
        Assumptions.assumeTrue(
                Files.isRegularFile(instanceDirectory.resolve(InstanceReaderService.INSTANCE_FILE_NAME)),
                "the real CurseForge instance is not present on this machine");

        final OperationResult<InstanceInfo> instanceResult =
                new InstanceReaderService(instanceDirectory).readInstance();

        assertTrue(instanceResult.isSuccess(), () -> instanceResult.isFailure()
                ? instanceResult.getError().toString() : "unexpected success");
        final InstanceInfo instance = instanceResult.getValue();
        assertEquals(1503412, instance.packProjectId());
        assertEquals(10203019, instance.packFileId());
        assertEquals(10203038, instance.serverFilesFileId());
        assertEquals("Vault Hunters Third Edition Remastered", instance.packName());
        assertEquals("4.0.3", instance.packVersion());
        assertEquals("1.18.2", instance.minecraftVersion());
        assertEquals("40.3.11", instance.forgeVersion());

        final List<ModReference> addedMods = instance.addedMods();
        assertEquals(5, addedMods.size());
        assertEquals(
                Set.of(274259, 1023364, 361977, 817461, 678384),
                addedMods.stream().map(ModReference::projectId).collect(Collectors.toSet()));

        final OperationResult<ModClassification> classificationResult =
                new ModClassificationService().classifyAll(addedMods);
        assertTrue(classificationResult.isSuccess());
        final ModClassification classification = classificationResult.getValue();
        assertEquals(
                Set.of(274259, 1023364),
                classification.getModsForSide(ModSide.BOTH)
                        .stream().map(ModReference::projectId).collect(Collectors.toSet()));
        assertEquals(
                Set.of(361977, 817461),
                classification.getModsForSide(ModSide.CLIENT)
                        .stream().map(ModReference::projectId).collect(Collectors.toSet()));
        assertEquals(
                List.of(678384),
                classification.getModsForSide(ModSide.SHADERPACK)
                        .stream().map(ModReference::projectId).toList());
        assertEquals(List.of(), classification.unknownMods());
    }

    /**
     * With no instance at all, the built-in profile alone gives the same server: every
     * value the reader found in the instance matches the checked-in profile.
     */
    @Test
    void theBuiltInProfileAloneGivesTheSameServer() {
        final Path instanceDirectory = getInstanceDirectory();
        Assumptions.assumeTrue(
                Files.isRegularFile(instanceDirectory.resolve(InstanceReaderService.INSTANCE_FILE_NAME)),
                "the real CurseForge instance is not present on this machine");

        final OperationResult<PackProfile> profileResult = new BuiltInPackProfileService().getPackProfile();
        final OperationResult<InstanceInfo> instanceResult =
                new InstanceReaderService(instanceDirectory).readInstance();
        assertTrue(profileResult.isSuccess());
        assertTrue(instanceResult.isSuccess());

        final PackProfile profile = profileResult.getValue();
        final InstanceInfo instance = instanceResult.getValue();
        assertEquals(profile.packProjectId(), instance.packProjectId());
        assertEquals(profile.packFileId(), instance.packFileId());
        assertEquals(profile.serverFilesFileId(), instance.serverFilesFileId());
        assertEquals(profile.packName(), instance.packName());
        assertEquals(profile.packVersion(), instance.packVersion());
        assertEquals(profile.minecraftVersion(), instance.minecraftVersion());
        assertEquals(profile.forgeVersion(), instance.forgeVersion());
        // The profile's both-sides mods are exactly the instance's "both" mods.
        final OperationResult<ModClassification> classificationResult =
                new ModClassificationService().classifyAll(instance.addedMods());
        assertTrue(classificationResult.isSuccess());
        assertEquals(
                profile.bothSidesMods().stream().map(ModReference::projectId).collect(Collectors.toSet()),
                classificationResult.getValue()
                        .getModsForSide(ModSide.BOTH)
                        .stream().map(ModReference::projectId).collect(Collectors.toSet()));
    }
}
