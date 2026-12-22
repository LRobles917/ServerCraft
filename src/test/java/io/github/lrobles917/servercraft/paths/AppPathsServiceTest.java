package io.github.lrobles917.servercraft.paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link AppPathsService}: the per-OS layout, injected with a fake environment so no
 * test touches the real home folder.
 */
class AppPathsServiceTest {

    @Test
    void linuxUsesXdgDirectoriesWhenTheyAreSet(@TempDir final Path homeDirectory) {
        final Path configHome = homeDirectory.resolve("xdg-config");
        final Path dataHome = homeDirectory.resolve("xdg-data");
        final Path cacheHome = homeDirectory.resolve("xdg-cache");
        final Path stateHome = homeDirectory.resolve("xdg-state");
        final AppPathsService appPaths = new AppPathsService(
                Map.ofEntries(
                        Map.entry("HOME", homeDirectory.toString()),
                        Map.entry("XDG_CONFIG_HOME", configHome.toString()),
                        Map.entry("XDG_DATA_HOME", dataHome.toString()),
                        Map.entry("XDG_CACHE_HOME", cacheHome.toString()),
                        Map.entry("XDG_STATE_HOME", stateHome.toString())),
                "Linux", homeDirectory);

        assertEquals(configHome.resolve("servercraft"), appPaths.getConfigDirectory());
        assertEquals(dataHome.resolve("servercraft"), appPaths.getDataDirectory());
        assertEquals(cacheHome.resolve("servercraft"), appPaths.getCacheDirectory());
        assertEquals(stateHome.resolve("servercraft"), appPaths.getLogDirectory());
        assertEquals(
                stateHome.resolve("servercraft").resolve("servercraft.log"), appPaths.getLogFile());
    }

    @Test
    void linuxFallsBackToDotDirectoriesWhenXdgIsUnset(@TempDir final Path homeDirectory) {
        final AppPathsService appPaths = new AppPathsService(
                Map.of("HOME", homeDirectory.toString()), "Linux", homeDirectory);

        assertEquals(homeDirectory.resolve(".config/servercraft"), appPaths.getConfigDirectory());
        assertEquals(homeDirectory.resolve(".local/share/servercraft"), appPaths.getDataDirectory());
        assertEquals(homeDirectory.resolve(".cache/servercraft"), appPaths.getCacheDirectory());
        assertEquals(homeDirectory.resolve(".local/state/servercraft"), appPaths.getLogDirectory());
    }

    @Test
    void windowsUsesAppDataDirectories(@TempDir final Path homeDirectory) {
        final Path roamingDirectory = homeDirectory.resolve("AppData").resolve("Roaming");
        final Path localDirectory = homeDirectory.resolve("AppData").resolve("Local");
        final AppPathsService appPaths = new AppPathsService(
                Map.ofEntries(
                        Map.entry("APPDATA", roamingDirectory.toString()),
                        Map.entry("LOCALAPPDATA", localDirectory.toString())),
                "Windows 11", homeDirectory);

        assertEquals(roamingDirectory.resolve("ServerCraft"), appPaths.getConfigDirectory());
        assertEquals(roamingDirectory.resolve("ServerCraft"), appPaths.getDataDirectory());
        assertEquals(localDirectory.resolve("ServerCraft").resolve("cache"), appPaths.getCacheDirectory());
        assertEquals(roamingDirectory.resolve("ServerCraft").resolve("logs"), appPaths.getLogDirectory());
    }

    @Test
    void windowsFallsBackToDefaultAppDataWhenUnset(@TempDir final Path homeDirectory) {
        final AppPathsService appPaths = new AppPathsService(
                Map.of(), "Windows 11", homeDirectory);

        assertEquals(
                homeDirectory.resolve("AppData/Roaming/ServerCraft"), appPaths.getConfigDirectory());
        assertEquals(
                homeDirectory.resolve("AppData/Local/ServerCraft/cache"), appPaths.getCacheDirectory());
    }

    @Test
    void macOsUsesLibraryDirectories(@TempDir final Path homeDirectory) {
        final AppPathsService appPaths = new AppPathsService(
                Map.of("HOME", homeDirectory.toString()), "Mac OS X", homeDirectory);

        assertEquals(
                homeDirectory.resolve("Library/Application Support/ServerCraft"),
                appPaths.getConfigDirectory());
        assertEquals(
                homeDirectory.resolve("Library/Application Support/ServerCraft"),
                appPaths.getDataDirectory());
        assertEquals(
                homeDirectory.resolve("Library/Caches/servercraft"), appPaths.getCacheDirectory());
        assertEquals(homeDirectory.resolve("Library/Logs/ServerCraft"), appPaths.getLogDirectory());
    }

    @Test
    void ensureDirectoriesCreatesAllFour(@TempDir final Path homeDirectory) throws IOException {
        final Path configHome = homeDirectory.resolve("config");
        final AppPathsService appPaths = new AppPathsService(
                Map.ofEntries(
                        Map.entry("HOME", homeDirectory.toString()),
                        Map.entry("XDG_CONFIG_HOME", configHome.toString()),
                        Map.entry("XDG_DATA_HOME", homeDirectory.resolve("data").toString()),
                        Map.entry("XDG_CACHE_HOME", homeDirectory.resolve("cache").toString()),
                        Map.entry("XDG_STATE_HOME", homeDirectory.resolve("state").toString())),
                "Linux", homeDirectory);

        assertTrue(appPaths.ensureDirectories().isSuccess());
        assertTrue(Files.isDirectory(configHome.resolve("servercraft")));
        assertTrue(Files.isDirectory(homeDirectory.resolve("data/servercraft")));
        assertTrue(Files.isDirectory(homeDirectory.resolve("cache/servercraft")));
        assertTrue(Files.isDirectory(homeDirectory.resolve("state/servercraft")));
    }
}
