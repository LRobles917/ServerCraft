package io.github.lrobles917.servercraft.instance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.lrobles917.servercraft.download.CurseForgeFileService;

/**
 * Small CurseForge instances for tests, with the values of real ones.
 */
public final class InstanceFixtures {

    /**
     * Writes an instance of a pack ServerCraft doesn't know: Ambient Odyssey, on NeoForge.
     *
     * @param instanceDirectory the folder to fill, made when it is missing
     * @param addonsJson        the installed addons, as JSON objects with commas between them
     * @throws IOException when a file can't be written
     */
    public static void writeOtherPack(final Path instanceDirectory, final String addonsJson) throws IOException {
        Files.createDirectories(instanceDirectory);
        Files.writeString(instanceDirectory.resolve("minecraftinstance.json"), """
                {
                  "projectID": 1728576,
                  "fileID": 10183703,
                  "baseModLoader": { "type": 6, "forgeVersion": "21.1.268", "minecraftVersion": "1.21.1" },
                  "installedModpack": {
                    "installedFile": { "id": 10183703, "serverPackFileId": 10215995, "alternateFileId": 5 }
                  },
                  "installedAddons": [
                """ + addonsJson + """
                  ]
                }
                """);
        Files.writeString(instanceDirectory.resolve("manifest.json"), """
                { "name": "Ambient Odyssey", "version": "1.8.1",
                  "minecraft": { "version": "1.21.1", "recommendedRam": 10240,
                    "modLoaders": [ { "id": "neoforge-21.1.268", "primary": true } ] },
                  "files": [ ] }
                """);
    }

    /**
     * Writes a profile the owner put together, with jars, configs, a sign-in file, a world and
     * a log. Mod 1 says nothing about its side, 2 says it is for the game only, 3 is tagged for
     * servers and 4 for the game only.
     *
     * @param instanceDirectory the folder to fill
     * @throws IOException when a file can't be written
     */
    public static void writeOwnProfile(final Path instanceDirectory) throws IOException {
        final Path modsFolder = Files.createDirectories(instanceDirectory.resolve("mods"));
        writeModJar(modsFolder.resolve("big-machines-1.0.jar"), "bigmachines", false);
        writeModJar(modsFolder.resolve("shiny-shaders-1.0.jar"), "shinyshaders", true);
        writeModJar(modsFolder.resolve("machine-library-1.0.jar"), "machinelibrary", false);
        writeModJar(modsFolder.resolve("tagged-1.0.jar"), "tagged", false);
        for (final String textFile : List.of("config/machines.toml", "config/nested/deep.json", "config/ias.json",
                "config/reauth.toml", "kubejs/server_scripts/recipes.js", "scripts/old.zs",
                "saves/My world/level.dat", "logs/latest.log", "options.txt")) {
            Files.createDirectories(instanceDirectory.resolve(textFile).getParent());
            Files.writeString(instanceDirectory.resolve(textFile), "text of " + textFile);
        }
        Files.writeString(instanceDirectory.resolve("minecraftinstance.json"), """
                { "name": "My mix", "projectID": 0, "gameVersion": "1.21.1",
                  "baseModLoader": { "type": 6, "forgeVersion": "21.1.268", "minecraftVersion": "1.21.1" },
                  "manifest": { "name": "My mix", "files": [ ] },
                  "installedAddons": [
                """ + String.join(",\n", List.of(
                        createAddon(modsFolder, 1, "Big Machines", "big-machines", ""),
                        createAddon(modsFolder, 2, "Shiny Shaders", "shiny-shaders", ""),
                        createAddon(modsFolder, 3, "Machine Library", "machine-library", "\"Client\", \"Server\""),
                        createAddon(modsFolder, 4, "Tagged For Players", "tagged", "\"Client\""))) + "] }");
    }

    private static String createAddon(
            final Path modsFolder, final int projectId, final String name, final String slug, final String tags)
            throws IOException {
        final String fileName = slug + "-1.0.jar";
        return """
                { "addonID": %d, "name": "%s", "categoryClassID": 6,
                  "webSiteURL": "https://www.curseforge.com/minecraft/mc-mods/%s",
                  "installedFile": { "id": %d, "fileName": "%s", "gameVersion": [ %s ],
                    "hashes": [ { "type": 1, "value": "%s" } ] } }""".formatted(
                projectId, name, slug, projectId * 10, fileName, tags,
                CurseForgeFileService.computeSha1(modsFolder.resolve(fileName)));
    }

    /**
     * @param jarFile      where to write a mod's jar
     * @param modId        the mod's ID
     * @param isClientOnly true for a mod that says it is for the game only
     * @throws IOException when it can't be written
     */
    public static void writeModJar(final Path jarFile, final String modId, final boolean isClientOnly)
            throws IOException {
        try (ZipOutputStream jarStream = new ZipOutputStream(Files.newOutputStream(jarFile))) {
            jarStream.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            jarStream.write(((isClientOnly ? "clientSideOnly=true\n" : "")
                    + "[[mods]]\nmodId=\"" + modId + "\"\n").getBytes(StandardCharsets.UTF_8));
            jarStream.closeEntry();
        }
    }

    private InstanceFixtures() {
        throw new AssertionError("not instantiable");
    }
}
