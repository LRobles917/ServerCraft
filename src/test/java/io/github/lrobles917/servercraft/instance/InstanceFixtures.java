package io.github.lrobles917.servercraft.instance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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

    private InstanceFixtures() {
        throw new AssertionError("not instantiable");
    }
}
