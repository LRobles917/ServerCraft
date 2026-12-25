package io.github.lrobles917.servercraft.instance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link InstanceFinderService}: the folder chosen in the CurseForge app and its usual one,
 * and never an error when there is nothing to find.
 */
class InstanceFinderServiceTest {

    private static final String DESCRIPTION = " 1.8.1 \u00b7 Minecraft 1.21.1 \u00b7 NeoForge";

    @TempDir
    Path homeDirectory;

    private List<String> findDescriptions(final String operatingSystem, final Map<String, String> environment) {
        return InstanceFinderService.createFor(environment, operatingSystem, homeDirectory)
                .findInstances().stream().map(FoundInstance::describe).toList();
    }

    @Test
    void theFolderChosenInCurseForgeIsReadFromItsSettings() throws IOException {
        final Path gamesFolder = homeDirectory.resolve("Games");
        InstanceFixtures.writeOtherPack(gamesFolder.resolve("Instances/Odyssey"), "");
        InstanceFixtures.writeOtherPack(gamesFolder.resolve("Instances/Odyssey copy"), "");
        Files.createDirectories(gamesFolder.resolve("Instances/Not a pack"));
        Files.createDirectories(homeDirectory.resolve(".config/CurseForge"));
        Files.writeString(homeDirectory.resolve(".config/CurseForge/storage.json"), """
                { "auth": "not ours", "minecraft-settings": "{\\"minecraftRoot\\":\\"%s\\",\\"other\\":1}" }
                """.formatted(gamesFolder));

        assertEquals(List.of("Odyssey" + DESCRIPTION, "Odyssey copy" + DESCRIPTION),
                findDescriptions("Linux", Map.of()));
    }

    @Test
    void theUsualFoldersAreLookedAtOnEverySystem() throws IOException {
        InstanceFixtures.writeOtherPack(homeDirectory.resolve("curseforge/minecraft/Instances/Odyssey"), "");
        InstanceFixtures.writeOtherPack(
                homeDirectory.resolve("Documents/curseforge/minecraft/Instances/Second"), "");

        for (final String operatingSystem : List.of("Linux", "Windows 11", "Mac OS X")) {
            assertEquals(List.of("Odyssey" + DESCRIPTION, "Second" + DESCRIPTION),
                    findDescriptions(operatingSystem, Map.of()), operatingSystem);
        }
    }

    @Test
    void noCurseForgeOrBrokenSettingsFindNothing() throws IOException {
        assertEquals(List.of(), findDescriptions("Linux", Map.of()));

        final Path settingsFile = homeDirectory.resolve("roaming/CurseForge/storage.json");
        Files.createDirectories(settingsFile.getParent());
        final Map<String, String> environment = Map.of("APPDATA", homeDirectory.resolve("roaming").toString());
        for (final String settingsText : List.of("{ oops", "{}", "{\"minecraft-settings\": \"{ oops\"}",
                "{\"minecraft-settings\": \"[]\"}", "{\"minecraft-settings\": 4}")) {
            Files.writeString(settingsFile, settingsText);
            assertEquals(List.of(), findDescriptions("Windows 11", environment), settingsText);
        }
    }
}
