package io.github.lrobles917.servercraft.update;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link UpdatePreferenceService}: on by default, and a wish not to go online survives.
 */
class UpdatePreferenceServiceTest {

    @TempDir
    Path configDirectory;

    @Test
    void theCheckIsOnUntilTurnedOffAndTheChoiceIsRemembered() {
        final Path preferenceFile = configDirectory.resolve("new-folder").resolve("updates.json");
        final UpdatePreferenceService service = new UpdatePreferenceService(preferenceFile);
        assertTrue(service.isAutomaticCheckEnabled());

        assertTrue(service.setAutomaticCheckEnabled(false).isSuccess());
        assertFalse(new UpdatePreferenceService(preferenceFile).isAutomaticCheckEnabled());

        assertTrue(service.setAutomaticCheckEnabled(true).isSuccess());
        assertTrue(new UpdatePreferenceService(preferenceFile).isAutomaticCheckEnabled());
    }

    @Test
    void aDamagedFileCountsAsOff() throws IOException {
        final Path preferenceFile = configDirectory.resolve("updates.json");
        Files.writeString(preferenceFile, "{\"checkAutomatically\": fal");

        assertFalse(new UpdatePreferenceService(preferenceFile).isAutomaticCheckEnabled());
    }
}
