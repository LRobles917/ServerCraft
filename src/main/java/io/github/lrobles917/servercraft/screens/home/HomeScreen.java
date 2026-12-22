package io.github.lrobles917.servercraft.screens.home;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.Screen;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

/**
 * The launcher's home screen: the app's name, the pack it manages, where its files live
 * on this OS, and what the scaffold can do so far. The overview is loaded through the
 * background runner, so the window opens even before it arrives.
 */
public final class HomeScreen extends Screen {

    private final HomeService homeService;
    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;

    /**
     * @param homeService          supplies the screen's content
     * @param backgroundTaskRunner runs the content load off the UI thread
     * @param errorReporter        where a failed load is reported
     */
    public HomeScreen(
            final HomeService homeService,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter) {
        super("ServerCraft");
        this.homeService = homeService;
        this.backgroundTaskRunner = backgroundTaskRunner;
        this.errorReporter = errorReporter;
    }

    @Override
    protected Parent createRootNode() {
        final Label titleLabel = new Label("ServerCraft");
        titleLabel.getStyleClass().add("home-title");

        final Label subtitleLabel = new Label(
                "runs your " + HomeService.PACK_NAME + " server in a container");
        subtitleLabel.getStyleClass().add("home-subtitle");

        final Label dataLabel = new Label("Data folder");
        dataLabel.getStyleClass().add("home-paths-label");
        final Label dataValueLabel = new Label("\u2026");
        dataValueLabel.getStyleClass().add("home-paths-value");
        dataValueLabel.setWrapText(true);

        final Label logLabel = new Label("Log file");
        logLabel.getStyleClass().add("home-paths-label");
        final Label logValueLabel = new Label("\u2026");
        logValueLabel.getStyleClass().add("home-paths-value");
        logValueLabel.setWrapText(true);

        final GridPane pathsGrid = new GridPane();
        pathsGrid.getStyleClass().add("home-paths");
        pathsGrid.add(dataLabel, 0, 0);
        pathsGrid.add(dataValueLabel, 1, 0);
        pathsGrid.add(logLabel, 0, 1);
        pathsGrid.add(logValueLabel, 1, 1);

        final Label noteLabel = new Label();
        noteLabel.getStyleClass().add("home-note");
        noteLabel.setWrapText(true);

        backgroundTaskRunner.runInBackground(homeService::loadHomeOverview, overviewResult -> {
            if (overviewResult.isFailure()) {
                errorReporter.reportError(overviewResult.getError());
                return;
            }
            final HomeOverview overview = overviewResult.getValue();
            dataValueLabel.setText(overview.dataDirectory().toString());
            logValueLabel.setText(overview.logFile().toString());
            noteLabel.setText(overview.note() + " Version " + overview.version() + ".");
        });

        final VBox rootBox = new VBox(12, titleLabel, subtitleLabel, new Separator(), pathsGrid, noteLabel);
        rootBox.getStyleClass().add("home-screen");
        return rootBox;
    }
}
