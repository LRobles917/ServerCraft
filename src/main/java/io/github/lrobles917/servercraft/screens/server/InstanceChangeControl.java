package io.github.lrobles917.servercraft.screens.server;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.ui.ModSidesDialog;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/**
 * The server screen's line about a CurseForge instance that changed since the server was
 * set up (#41), with a button that puts added mods on the server. It takes no space while
 * there is nothing to say.
 */
public final class InstanceChangeControl {

    private final InstanceChangeService changeService;
    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;
    private final Consumer<String> logWriter;
    private final Label messageLabel = new Label();
    private final Button applyButton = new Button("Update the server");
    private final HBox rootNode;

    /**
     * @param changeService        finds and applies the change
     * @param backgroundTaskRunner runs both off the UI thread
     * @param errorReporter        where a failure is reported
     * @param logWriter            takes the line that says the change was applied
     */
    public InstanceChangeControl(
            final InstanceChangeService changeService,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter,
            final Consumer<String> logWriter) {
        this.changeService = Objects.requireNonNull(changeService, "changeService");
        this.backgroundTaskRunner = Objects.requireNonNull(backgroundTaskRunner, "backgroundTaskRunner");
        this.errorReporter = Objects.requireNonNull(errorReporter, "errorReporter");
        this.logWriter = Objects.requireNonNull(logWriter, "logWriter");
        messageLabel.setWrapText(true);
        messageLabel.setMaxWidth(Double.MAX_VALUE);
        messageLabel.getStyleClass().add("instance-change");
        HBox.setHgrow(messageLabel, Priority.ALWAYS);
        applyButton.setMinWidth(Button.USE_PREF_SIZE);
        applyButton.managedProperty().bind(applyButton.visibleProperty());
        this.rootNode = new HBox(messageLabel, applyButton);
        rootNode.getStyleClass().add("server-row");
        rootNode.managedProperty().bind(rootNode.visibleProperty());
        rootNode.setVisible(false);
    }

    /**
     * @return the control's nodes, for the server card
     */
    public Node getRootNode() {
        return rootNode;
    }

    /**
     * Compares the server with its instance again and shows or hides the line.
     */
    public void refresh() {
        backgroundTaskRunner.runInBackground(changeService::findNotice, noticeResult -> {
            // A server that can't be read is reported by the rest of the screen.
            final Optional<InstanceChangeService.Notice> notice =
                    noticeResult.isSuccess() ? noticeResult.getValue() : Optional.empty();
            notice.ifPresent(this::showNotice);
            rootNode.setVisible(notice.isPresent());
        });
    }

    private void showNotice(final InstanceChangeService.Notice notice) {
        messageLabel.setText(notice.message());
        applyButton.setVisible(notice.change().canApply());
        applyButton.setDisable(false);
        applyButton.setOnAction(ignoredEvent -> applyChange(notice));
    }

    private void applyChange(final InstanceChangeService.Notice notice) {
        if (notice.change().unsortedMods().isEmpty()) {
            storeChange(notice);
            return;
        }
        new ModSidesDialog(
                notice.change().unsortedMods(),
                changeService.getOwnerModSidesFile(),
                rootNode.getScene().getWindow())
                .showAndWait()
                .ifPresent(chosenSides -> saveModSides(chosenSides, notice));
    }

    private void saveModSides(final Map<Integer, ModSide> chosenSides, final InstanceChangeService.Notice notice) {
        backgroundTaskRunner.runInBackground(() -> changeService.saveModSides(chosenSides), saveResult -> {
            if (saveResult.isFailure()) {
                errorReporter.reportError(saveResult.getError());
                return;
            }
            storeChange(notice);
        });
    }

    private void storeChange(final InstanceChangeService.Notice notice) {
        applyButton.setDisable(true);
        backgroundTaskRunner.runInBackground(() -> changeService.applyChange(notice), applyResult -> {
            if (applyResult.isFailure()) {
                errorReporter.reportError(applyResult.getError());
            } else {
                logWriter.accept("[ServerCraft] " + applyResult.getValue());
            }
            refresh();
        });
    }
}
