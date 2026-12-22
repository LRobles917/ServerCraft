package io.github.lrobles917.servercraft.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ThemePreferenceService}: light unless dark was saved, and a broken file never
 * becomes an error.
 */
class ThemePreferenceServiceTest {

    @Test
    void noFileMeansLight(@TempDir final Path configDirectory) {
        assertEquals(Theme.LIGHT,
                new ThemePreferenceService(configDirectory.resolve("launcher.json")).readTheme());
    }

    @Test
    void aSavedThemeIsReadBack(@TempDir final Path configDirectory) {
        final ThemePreferenceService preferenceService =
                new ThemePreferenceService(configDirectory.resolve("nested/launcher.json"));

        assertTrue(preferenceService.writeTheme(Theme.DARK).isSuccess());
        assertEquals(Theme.DARK, preferenceService.readTheme());
        assertTrue(preferenceService.writeTheme(Theme.LIGHT).isSuccess());
        assertEquals(Theme.LIGHT, preferenceService.readTheme());
    }

    @Test
    void aBrokenFileMeansLight(@TempDir final Path configDirectory) throws IOException {
        final Path preferenceFile = configDirectory.resolve("launcher.json");
        Files.writeString(preferenceFile, "{ not json");
        assertEquals(Theme.LIGHT, new ThemePreferenceService(preferenceFile).readTheme());
        Files.writeString(preferenceFile, "{ \"theme\": \"purple\" }");
        assertEquals(Theme.LIGHT, new ThemePreferenceService(preferenceFile).readTheme());
    }

    @Test
    void theToggleAlternates() {
        assertEquals(Theme.DARK, Theme.LIGHT.getOppositeTheme());
        assertEquals(Theme.LIGHT, Theme.DARK.getOppositeTheme());
    }
}
