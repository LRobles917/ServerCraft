package io.github.lrobles917.servercraft.screens.home;

import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.paths.AppPathsService;

/**
 * Feeds the home screen. Scaffold logic from #2: everything it reports comes from the
 * injected version and {@link AppPathsService}, so the screen is a working example of the
 * Screen/Service split while the real screens (#4, #5) are still to come.
 */
public final class HomeService implements Service {

    /**
     * The modpack ServerCraft runs, as decided in the planning issues.
     */
    static final String PACK_NAME = "Vault Hunters Third Edition Remastered 4.0.3";

    /**
     * What the home screen tells the user this scaffold can do.
     */
    static final String SCAFFOLD_NOTE = "Scaffold (#2): setup, the server controls and the"
            + " generated Compose file arrive with #4 and #5; headless mode answers 'status'.";

    private final String applicationVersion;
    private final AppPathsService appPaths;

    /**
     * @param applicationVersion the launcher's version, from the build
     * @param appPaths           the per-OS paths shown on the home screen
     */
    public HomeService(final String applicationVersion, final AppPathsService appPaths) {
        this.applicationVersion = Objects.requireNonNull(applicationVersion, "applicationVersion");
        this.appPaths = Objects.requireNonNull(appPaths, "appPaths");
    }

    /**
     * @return the home screen's content, never an exception
     */
    public OperationResult<HomeOverview> loadHomeOverview() {
        return OperationResult.success(new HomeOverview(
                applicationVersion,
                PACK_NAME,
                appPaths.getDataDirectory(),
                appPaths.getLogFile(),
                SCAFFOLD_NOTE));
    }
}
