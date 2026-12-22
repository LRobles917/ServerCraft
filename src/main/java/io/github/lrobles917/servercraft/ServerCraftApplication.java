package io.github.lrobles917.servercraft;

import java.util.List;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorLogWriter;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.headless.HeadlessMain;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.screens.home.HomeScreen;
import io.github.lrobles917.servercraft.screens.home.HomeService;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * Entry point: with {@code --headless <command>} it runs the same services without a
 * window (for starting on boot, #8); otherwise it opens the launcher window.
 *
 * <p>Error handling is installed first, so anything unexpected becomes a dialog plus a
 * log entry, never a dead window. The window shows the home screen; the setup and server
 * screens arrive with #4 and #5.
 */
public final class ServerCraftApplication extends Application {

    private static final String WINDOW_TITLE = "ServerCraft";
    private static final double WINDOW_WIDTH = 880;
    private static final double WINDOW_HEIGHT = 560;
    private static final String APPLICATION_VERSION = "0.1.0";
    private static final String STYLESHEET_RESOURCE = "servercraft.css";

    private BackgroundTaskRunner backgroundTaskRunner;

    public static void main(final String[] commandLineArguments) {
        final List<String> arguments = List.of(commandLineArguments);
        if (!arguments.isEmpty() && arguments.getFirst().equals("--headless")) {
            System.exit(HeadlessMain.run(
                    arguments.subList(1, arguments.size()),
                    AppPathsService.forCurrentSystem(),
                    System.out));
        }
        launch(commandLineArguments);
    }

    @Override
    public void start(final Stage primaryStage) {
        final AppPathsService appPaths = AppPathsService.forCurrentSystem();
        final ErrorReporter errorReporter = new ErrorReporter(
                new ErrorLogWriter(appPaths.getLogFile()), Platform::runLater);
        errorReporter.installAsDefaultUncaughtExceptionHandler();
        errorReporter.setOwnerWindow(primaryStage);

        final var directoriesResult = appPaths.ensureDirectories();
        if (directoriesResult.isFailure()) {
            // Keep going: the log writer itself needs no directory until it writes, and
            // the window stays usable while the user fixes their home folder.
            errorReporter.reportError(directoriesResult.getError());
        }

        backgroundTaskRunner = new BackgroundTaskRunner(Platform::runLater);
        final HomeScreen homeScreen = new HomeScreen(
                new HomeService(APPLICATION_VERSION, appPaths), backgroundTaskRunner, errorReporter);

        final Scene launcherScene = new Scene(homeScreen.getRootNode(), WINDOW_WIDTH, WINDOW_HEIGHT);
        final String stylesheet = getClass().getResource(STYLESHEET_RESOURCE).toExternalForm();
        launcherScene.getStylesheets().add(stylesheet);
        primaryStage.setTitle(WINDOW_TITLE);
        primaryStage.setMinWidth(640);
        primaryStage.setMinHeight(400);
        primaryStage.setScene(launcherScene);
        primaryStage.show();
    }

    @Override
    public void stop() {
        if (backgroundTaskRunner != null) {
            backgroundTaskRunner.close();
        }
    }
}
