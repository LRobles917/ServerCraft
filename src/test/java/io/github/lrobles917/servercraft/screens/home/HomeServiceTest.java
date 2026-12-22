package io.github.lrobles917.servercraft.screens.home;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link HomeService}: the home overview reports the injected version and the per-OS
 * paths, never an exception.
 */
class HomeServiceTest {

    @Test
    void loadHomeOverviewReportsVersionPackAndPaths(@TempDir final Path homeDirectory) {
        final AppPathsService appPaths = new AppPathsService(
                Map.of("HOME", homeDirectory.toString()), "Linux", homeDirectory);
        final HomeService homeService = new HomeService("0.1.0", appPaths);

        final OperationResult<HomeOverview> overviewResult = homeService.loadHomeOverview();

        assertTrue(overviewResult.isSuccess());
        final HomeOverview overview = overviewResult.getValue();
        assertEquals("0.1.0", overview.version());
        assertTrue(overview.packName().contains("Vault Hunters"));
        assertEquals(appPaths.getDataDirectory(), overview.dataDirectory());
        assertEquals(appPaths.getLogFile(), overview.logFile());
        assertTrue(overview.note().startsWith("Scaffold"));
    }
}
