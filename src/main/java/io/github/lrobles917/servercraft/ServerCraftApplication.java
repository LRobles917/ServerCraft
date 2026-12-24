package io.github.lrobles917.servercraft;

import java.nio.file.Files;
import java.nio.file.Path;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorLogWriter;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.runtime.ProcessCommandRunner;
import io.github.lrobles917.servercraft.screens.server.ServerScreen;
import io.github.lrobles917.servercraft.screens.setup.SetupScreen;
import io.github.lrobles917.servercraft.theme.ThemePreferenceService;
import io.github.lrobles917.servercraft.ui.ScreenNavigator;
import io.github.lrobles917.servercraft.ui.ThemeSwitcher;
import io.github.lrobles917.servercraft.ui.UpdateControl;
import io.github.lrobles917.servercraft.ui.UpdateControlHost;
import io.github.lrobles917.servercraft.update.UpdatePreferenceService;
import io.github.lrobles917.servercraft.update.UpdateService;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.image.Image;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

/**
 * The launcher window, opened by {@link ServerCraftMain}. Error handling is installed
 * first, so anything unexpected becomes a dialog plus a log entry, never a dead window.
 *
 * <p>On first run (no {@code server.json}) the window opens on the setup screen; after
 * setup it opens on the server screen, whose Settings button returns to setup.
 */
public final class ServerCraftApplication extends Application {

    private static final String WINDOW_TITLE = "ServerCraft";
    /** The window's preferred size: tall enough for the whole setup form. */
    private static final double WINDOW_WIDTH = 980;
    private static final double WINDOW_HEIGHT = 1000;
    /** Room left around the window when the screen is smaller than the preferred size. */
    private static final double SCREEN_MARGIN = 24;
    private static final String STYLESHEET_RESOURCE = "servercraft.css";
    /** Copied from {@code packaging/icon} by the build. */
    private static final String ICON_RESOURCE = "servercraft.png";

    private BackgroundTaskRunner backgroundTaskRunner;
    private ServerScreen serverScreen;
    private ThemeSwitcher themeSwitcher;
    private UpdateControl updateControl;

    @Override
    public void start(final Stage primaryStage) {
        final AppPathsService appPaths = AppPathsService.forCurrentSystem();
        final ErrorReporter errorReporter = new ErrorReporter(
                new ErrorLogWriter(appPaths.getLogFile()), Platform::runLater);
        errorReporter.installAsDefaultUncaughtExceptionHandler();
        errorReporter.setOwnerWindow(primaryStage);

        final OperationResult<Void> directoriesResult = appPaths.ensureDirectories();
        if (directoriesResult.isFailure()) {
            // Keep going: the window stays usable while the user fixes their home folder.
            errorReporter.reportError(directoriesResult.getError());
        }

        backgroundTaskRunner = new BackgroundTaskRunner(Platform::runLater);
        final String stylesheet = getClass().getResource(STYLESHEET_RESOURCE).toExternalForm();
        themeSwitcher = new ThemeSwitcher(
                stylesheet,
                new ThemePreferenceService(
                        appPaths.getConfigDirectory().resolve(ThemePreferenceService.PREFERENCE_FILE_NAME)),
                backgroundTaskRunner,
                errorReporter);
        themeSwitcher.applyToAllWindows();
        final ScreenNavigator screenNavigator = new ScreenNavigator(errorReporter);
        updateControl = new UpdateControl(
                UpdateService.forCurrentSystem(appPaths, System.getenv(), new ProcessCommandRunner()),
                new UpdatePreferenceService(
                        appPaths.getConfigDirectory().resolve(UpdatePreferenceService.PREFERENCE_FILE_NAME)),
                backgroundTaskRunner,
                errorReporter,
                createUpdateControlHost(screenNavigator));
        final boolean firstRun = !Files.isRegularFile(
                appPaths.getConfigDirectory().resolve("server.json"));
        final ServerScreen createdServerScreen = new ServerScreen(
                appPaths, backgroundTaskRunner, errorReporter, themeSwitcher,
                () -> screenNavigator.showScreen(setupScreen(appPaths, screenNavigator, errorReporter)));
        this.serverScreen = createdServerScreen;
        final SetupScreen createdSetupScreen =
                setupScreen(appPaths, screenNavigator, errorReporter);
        if (firstRun) {
            screenNavigator.showScreen(createdSetupScreen);
        } else {
            screenNavigator.showScreen(createdServerScreen);
        }

        final Rectangle2D usableScreenArea = javafx.stage.Screen.getPrimary().getVisualBounds();
        final double windowWidth = Math.min(WINDOW_WIDTH, usableScreenArea.getWidth() - SCREEN_MARGIN);
        final double windowHeight = Math.min(WINDOW_HEIGHT, usableScreenArea.getHeight() - SCREEN_MARGIN);
        // The update bar stays above whichever screen is showing.
        final BorderPane windowPane = new BorderPane(screenNavigator.getRootNode());
        windowPane.setTop(updateControl.getBarNode());
        final Scene launcherScene = new Scene(windowPane, windowWidth, windowHeight);
        primaryStage.setTitle(WINDOW_TITLE);
        primaryStage.getIcons().add(new Image(getClass().getResource(ICON_RESOURCE).toExternalForm()));
        primaryStage.setMinWidth(640);
        primaryStage.setMinHeight(480);
        primaryStage.setScene(launcherScene);
        primaryStage.show();
        fitStageToScreen(primaryStage, usableScreenArea);
        updateControl.startChecking();
    }

    private UpdateControlHost createUpdateControlHost(final ScreenNavigator screenNavigator) {
        return new UpdateControlHost() {
            @Override
            public void openWebPage(final String webAddress) {
                getHostServices().showDocument(webAddress);
            }

            @Override
            public boolean isServerBusy() {
                return serverScreen != null && serverScreen.isServerBusy();
            }

            @Override
            public boolean hasUnsavedInput() {
                // Everything typed on the server screen is saved or sent right away.
                return !screenNavigator.isShowing(serverScreen);
            }

            @Override
            public void closeApplication() {
                Platform.exit();
            }
        };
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

    private SetupScreen setupScreen(
            final AppPathsService appPaths,
            final ScreenNavigator screenNavigator,
            final ErrorReporter errorReporter) {
        return new SetupScreen(appPaths, backgroundTaskRunner, errorReporter, themeSwitcher, updateControl, saveSummary -> {
            final Alert savedDialog = new Alert(Alert.AlertType.INFORMATION);
            savedDialog.setTitle("Setup saved");
            savedDialog.setHeaderText(saveSummary);
            savedDialog.showAndWait();
            screenNavigator.showScreen(serverScreen);
        }, webAddress -> getHostServices().showDocument(webAddress));
    }

    @Override
    public void stop() {
        if (updateControl != null) {
            updateControl.close();
        }
        if (serverScreen != null) {
            serverScreen.closeResources();
        }
        if (backgroundTaskRunner != null) {
            backgroundTaskRunner.close();
        }
    }
}
