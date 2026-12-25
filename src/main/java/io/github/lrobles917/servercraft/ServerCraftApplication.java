package io.github.lrobles917.servercraft;

import java.nio.file.Path;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorLogWriter;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.screens.server.ServerScreen;
import io.github.lrobles917.servercraft.screens.servers.ServersScreen;
import io.github.lrobles917.servercraft.screens.setup.SetupScreen;
import io.github.lrobles917.servercraft.screens.setup.SetupTarget;
import io.github.lrobles917.servercraft.theme.ThemePreferenceService;
import io.github.lrobles917.servercraft.ui.ScreenNavigator;
import io.github.lrobles917.servercraft.ui.ThemeSwitcher;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.image.Image;
import javafx.stage.Stage;

/**
 * The launcher window, opened by {@link ServerCraftMain}. Error handling is installed
 * first, so anything unexpected becomes a dialog plus a log entry, never a dead window.
 *
 * <p>On first run (nothing set up yet) the window opens on the setup screen; after
 * setup it opens on the server screen, which leads to the settings and to the servers
 * screen (#42).
 */
public final class ServerCraftApplication extends Application {

    private static final String WINDOW_TITLE = "ServerCraft";
    /** The window's preferred size: tall enough for the whole setup form. */
    private static final double WINDOW_WIDTH = 980;
    private static final double WINDOW_HEIGHT = 1000;
    private static final double DIALOG_WIDTH = 560;
    /** Room left around the window when the screen is smaller than the preferred size. */
    private static final double SCREEN_MARGIN = 24;
    private static final String STYLESHEET_RESOURCE = "servercraft.css";
    /** Copied from {@code packaging/icon} by the build. */
    private static final String ICON_RESOURCE = "servercraft.png";

    private BackgroundTaskRunner backgroundTaskRunner;
    private AppPathsService appPaths;
    private ErrorReporter errorReporter;
    private ProfileStoreService profileStore;
    private ScreenNavigator screenNavigator;
    private ServerScreen serverScreen;
    private ThemeSwitcher themeSwitcher;

    @Override
    public void start(final Stage primaryStage) {
        appPaths = AppPathsService.forCurrentSystem();
        errorReporter = new ErrorReporter(
                new ErrorLogWriter(appPaths.getLogFile()), Platform::runLater);
        errorReporter.installAsDefaultUncaughtExceptionHandler();
        errorReporter.setOwnerWindow(primaryStage);

        final OperationResult<Void> directoriesResult = appPaths.ensureDirectories();
        if (directoriesResult.isFailure()) {
            // Keep going: the window stays usable while the user fixes their home folder.
            errorReporter.reportError(directoriesResult.getError());
        }

        profileStore = new ProfileStoreService(appPaths);
        backgroundTaskRunner = new BackgroundTaskRunner(Platform::runLater);
        final String stylesheet = getClass().getResource(STYLESHEET_RESOURCE).toExternalForm();
        themeSwitcher = new ThemeSwitcher(
                stylesheet,
                new ThemePreferenceService(
                        appPaths.getConfigDirectory().resolve(ThemePreferenceService.PREFERENCE_FILE_NAME)),
                backgroundTaskRunner,
                errorReporter);
        themeSwitcher.applyToAllWindows();
        screenNavigator = new ScreenNavigator(errorReporter);
        serverScreen = new ServerScreen(
                appPaths, backgroundTaskRunner, errorReporter, themeSwitcher,
                new ServerScreen.ServerNavigation(
                        this::showActiveServerSettings, this::showServersScreen,
                        () -> showSetup(SetupTarget.newServer(), this::showServersScreen)));
        if (profileStore.isConfigured()) {
            showServerScreen();
        } else {
            showSetup(SetupTarget.firstServer(), this::showServerScreen);
        }

        final Rectangle2D usableScreenArea = javafx.stage.Screen.getPrimary().getVisualBounds();
        final double windowWidth = Math.min(WINDOW_WIDTH, usableScreenArea.getWidth() - SCREEN_MARGIN);
        final double windowHeight = Math.min(WINDOW_HEIGHT, usableScreenArea.getHeight() - SCREEN_MARGIN);
        final Scene launcherScene = new Scene(screenNavigator.getRootNode(), windowWidth, windowHeight);
        primaryStage.setTitle(WINDOW_TITLE);
        primaryStage.getIcons().add(new Image(getClass().getResource(ICON_RESOURCE).toExternalForm()));
        primaryStage.setMinWidth(640);
        primaryStage.setMinHeight(480);
        primaryStage.setScene(launcherScene);
        primaryStage.show();
        fitStageToScreen(primaryStage, usableScreenArea);
    }

    /**
     * The scene size leaves out the title bar, so a window sized to the screen can still
     * reach past its bottom edge. Once shown, the stage's real size is known: shrink it
     * to the usable screen area and center it there.
     */
    private static void fitStageToScreen(final Stage stage, final Rectangle2D usableScreenArea) {
        if (stage.getHeight() > usableScreenArea.getHeight()) {
            stage.setHeight(usableScreenArea.getHeight());
        }
        if (stage.getWidth() > usableScreenArea.getWidth()) {
            stage.setWidth(usableScreenArea.getWidth());
        }
        stage.setX(usableScreenArea.getMinX() + (usableScreenArea.getWidth() - stage.getWidth()) / 2);
        stage.setY(usableScreenArea.getMinY() + (usableScreenArea.getHeight() - stage.getHeight()) / 2);
    }

    private void showServerScreen() {
        screenNavigator.showScreen(serverScreen);
    }

    private void showServersScreen() {
        screenNavigator.showScreen(new ServersScreen(
                appPaths, backgroundTaskRunner, errorReporter, themeSwitcher,
                new ServersScreen.ServersNavigation(
                        this::showServerScreen,
                        () -> showSetup(SetupTarget.newServer(), this::showServersScreen),
                        serverId -> showSetup(SetupTarget.existingServer(serverId), this::showServersScreen),
                        serverId -> {
                            showServerScreen();
                            serverScreen.askToSwitch(serverId);
                        })));
    }

    private void showActiveServerSettings() {
        backgroundTaskRunner.runInBackground(profileStore::readActiveProfileId, idResult -> {
            if (idResult.isFailure()) {
                errorReporter.reportError(idResult.getError());
                return;
            }
            showSetup(SetupTarget.existingServer(idResult.getValue()), this::showServerScreen);
        });
    }

    private void showSetup(final SetupTarget target, final Runnable goBack) {
        screenNavigator.showScreen(new SetupScreen(
                appPaths, backgroundTaskRunner, errorReporter, themeSwitcher, target,
                saveSummary -> {
                    final Alert savedDialog = new Alert(Alert.AlertType.INFORMATION);
                    savedDialog.setTitle("Setup saved");
                    savedDialog.setHeaderText(saveSummary);
                    savedDialog.getDialogPane().setPrefWidth(DIALOG_WIDTH);
                    savedDialog.showAndWait();
                    goBack.run();
                },
                goBack,
                webAddress -> getHostServices().showDocument(webAddress)));
    }

    @Override
    public void stop() {
        if (serverScreen != null) {
            serverScreen.closeResources();
        }
        if (backgroundTaskRunner != null) {
            backgroundTaskRunner.close();
        }
    }
}
