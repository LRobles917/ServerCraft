package io.github.lrobles917.servercraft.ui;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.update.AppVersion;
import io.github.lrobles917.servercraft.update.AvailableUpdate;
import io.github.lrobles917.servercraft.update.InstallMethod;
import io.github.lrobles917.servercraft.update.InstallOutcome;
import io.github.lrobles917.servercraft.update.UpdatePreferenceService;
import io.github.lrobles917.servercraft.update.UpdateService;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * Tells the user about a newer ServerCraft and installs it when they ask: a bar above
 * whichever screen is showing, plus the Updates section in the settings. All methods
 * belong on the UI thread; {@link UpdateService} does the work off it.
 */
public final class UpdateControl {

    private static final Duration CHECK_INTERVAL = Duration.hours(6);
    private static final double PROGRESS_BAR_WIDTH = 180;

    private final UpdateService updateService;
    private final UpdatePreferenceService preferenceService;
    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;
    private final UpdateControlHost host;

    private final Label messageLabel = new Label();
    private final HBox actionsBox = new HBox(8);
    private final HBox barNode;
    private final Timeline regularCheck;

    /** True from pressing Update until it fails: a new check must not replace the bar then. */
    private boolean isUpdating;
    private Optional<AppVersion> postponedVersion = Optional.empty();
    private AtomicBoolean downloadCancelled = new AtomicBoolean();

    /**
     * @param updateService        finds, downloads and installs updates
     * @param preferenceService    remembers whether to look for them automatically
     * @param backgroundTaskRunner runs that work off the UI thread
     * @param errorReporter        where a failed update is reported
     * @param host                 the window this control sits in
     */
    public UpdateControl(
            final UpdateService updateService,
            final UpdatePreferenceService preferenceService,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter,
            final UpdateControlHost host) {
        this.updateService = Objects.requireNonNull(updateService, "updateService");
        this.preferenceService = Objects.requireNonNull(preferenceService, "preferenceService");
        this.backgroundTaskRunner = Objects.requireNonNull(backgroundTaskRunner, "backgroundTaskRunner");
        this.errorReporter = Objects.requireNonNull(errorReporter, "errorReporter");
        this.host = Objects.requireNonNull(host, "host");
        this.barNode = createBarNode();
        this.regularCheck = new Timeline(new KeyFrame(CHECK_INTERVAL, ignoredEvent -> checkAutomatically()));
        this.regularCheck.setCycleCount(Animation.INDEFINITE);
    }

    /**
     * @return the bar, which takes no room while there is nothing to say
     */
    public Node getBarNode() {
        return barNode;
    }

    /**
     * Looks for an update now and every few hours, unless the user turned that off. Also
     * says so if the last Windows update failed after ServerCraft had closed.
     */
    public void startChecking() {
        backgroundTaskRunner.runInBackground(
                () -> OperationResult.success(updateService.takeLastInstallProblem()),
                problemResult -> {
                    if (problemResult.isSuccess()) {
                        problemResult.getValue().ifPresent(errorReporter::reportError);
                    }
                });
        checkAutomatically();
        regularCheck.play();
    }

    /**
     * Stops the regular check and a running download; call it when the window closes.
     */
    public void close() {
        regularCheck.stop();
        downloadCancelled.set(true);
    }

    /**
     * @return a new copy of the Updates section's content: the version, Check now and the
     *         switch for automatic checks
     */
    public Node createSettingsContent() {
        final OperationResult<AppVersion> versionResult = updateService.readCurrentVersion();
        final Label versionLabel = new Label(versionResult.isSuccess()
                ? "ServerCraft " + versionResult.getValue()
                : versionResult.getError().getErrorTitle());
        versionLabel.getStyleClass().add("field-label");
        final Label resultLabel = new Label();
        resultLabel.getStyleClass().add("field-note");
        resultLabel.setWrapText(true);
        final Button checkButton = new Button("Check now");
        checkButton.setOnAction(ignoredEvent -> {
            checkButton.setDisable(true);
            resultLabel.setText("Checking\u2026");
            checkNow(resultText -> {
                checkButton.setDisable(false);
                resultLabel.setText(resultText);
            });
        });
        final HBox versionRow = new HBox(12, versionLabel, checkButton, resultLabel);
        versionRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(resultLabel, Priority.ALWAYS);

        final CheckBox automaticCheckBox = new CheckBox("Look for updates automatically");
        automaticCheckBox.setSelected(preferenceService.isAutomaticCheckEnabled());
        automaticCheckBox.setOnAction(ignoredEvent -> saveAutomaticCheck(automaticCheckBox));
        final Label privacyNote = new Label("Asks GitHub for the newest version when ServerCraft opens and every"
                + " few hours. Nothing about you or your server is sent.");
        privacyNote.getStyleClass().add("field-note");
        privacyNote.setWrapText(true);
        return new VBox(8, versionRow, automaticCheckBox, privacyNote);
    }

    private HBox createBarNode() {
        messageLabel.setWrapText(true);
        messageLabel.setMinHeight(Region.USE_PREF_SIZE);
        messageLabel.setMaxWidth(Double.MAX_VALUE);
        messageLabel.getStyleClass().add("update-message");
        HBox.setHgrow(messageLabel, Priority.ALWAYS);
        actionsBox.setAlignment(Pos.CENTER_RIGHT);
        actionsBox.setMinWidth(Region.USE_PREF_SIZE);
        final HBox bar = new HBox(16, messageLabel, actionsBox);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("update-bar");
        bar.managedProperty().bind(bar.visibleProperty());
        bar.setVisible(false);
        return bar;
    }

    private void saveAutomaticCheck(final CheckBox automaticCheckBox) {
        final boolean isEnabled = automaticCheckBox.isSelected();
        backgroundTaskRunner.runInBackground(
                () -> preferenceService.setAutomaticCheckEnabled(isEnabled),
                saveResult -> {
                    if (saveResult.isFailure()) {
                        automaticCheckBox.setSelected(!isEnabled);
                        errorReporter.reportError(saveResult.getError());
                    }
                });
    }

    /**
     * Nobody asked for this check, so a failure (such as being offline) stays silent.
     */
    private void checkAutomatically() {
        backgroundTaskRunner.runInBackground(
                () -> preferenceService.isAutomaticCheckEnabled()
                        ? updateService.findUpdate()
                        : OperationResult.success(Optional.<AvailableUpdate>empty()),
                checkResult -> {
                    if (checkResult.isFailure() || isUpdating) {
                        return;
                    }
                    checkResult.getValue()
                            .filter(update -> !postponedVersion.equals(Optional.of(update.version())))
                            .ifPresent(update -> showOffer(update, describeUpdate(update)));
                });
    }

    private void checkNow(final Consumer<String> resultTextReceiver) {
        if (isUpdating) {
            resultTextReceiver.accept("An update is already being installed.");
            return;
        }
        backgroundTaskRunner.runInBackground(updateService::findUpdate, checkResult -> {
            if (checkResult.isFailure()) {
                resultTextReceiver.accept(checkResult.getError().getErrorMessage() + " "
                        + checkResult.getError().getSuggestedAction());
                return;
            }
            final Optional<AvailableUpdate> foundUpdate = checkResult.getValue();
            if (foundUpdate.isEmpty()) {
                resultTextReceiver.accept("You have the newest version.");
                return;
            }
            if (!isUpdating) {
                showOffer(foundUpdate.get(), describeUpdate(foundUpdate.get()));
            }
            resultTextReceiver.accept("Version " + foundUpdate.get().version()
                    + " is available: see the top of the window.");
        });
    }

    private static String describeUpdate(final AvailableUpdate update) {
        final String availability = "ServerCraft " + update.version() + " is available.";
        return switch (update.installMethod()) {
            case WINDOWS_INSTALLER -> availability
                    + " ServerCraft closes to update, then opens again. A running server keeps running.";
            case RPM_PACKAGE, DEB_PACKAGE -> availability
                    + " Your system asks for your password. A running server keeps running.";
            case BY_HAND -> availability;
        };
    }

    private void showOffer(final AvailableUpdate update, final String messageText) {
        isUpdating = false;
        final Button laterButton = new Button("Later");
        laterButton.setOnAction(ignoredEvent -> {
            postponedVersion = Optional.of(update.version());
            releaseFocus();
            barNode.setVisible(false);
        });
        final Button whatsNewButton = new Button("What's new");
        whatsNewButton.setOnAction(ignoredEvent -> host.openWebPage(update.releasePageUrl().toString()));
        if (!update.isInstallable()) {
            whatsNewButton.setText("Open the download page");
            whatsNewButton.getStyleClass().add("primary-button");
            showBar(messageText, List.of(whatsNewButton, laterButton));
            return;
        }
        final Button updateButton = new Button("Update");
        updateButton.getStyleClass().add("primary-button");
        updateButton.setOnAction(ignoredEvent -> downloadUpdate(update));
        showBar(messageText, List.of(updateButton, whatsNewButton, laterButton));
    }

    private void downloadUpdate(final AvailableUpdate update) {
        if (host.isServerBusy()) {
            showOffer(update, "The server is starting or stopping. Press Update once that has finished.");
            return;
        }
        isUpdating = true;
        final AtomicBoolean isCancelled = new AtomicBoolean();
        downloadCancelled = isCancelled;
        final ProgressBar progressBar = new ProgressBar(0);
        progressBar.setPrefWidth(PROGRESS_BAR_WIDTH);
        final Button cancelButton = new Button("Cancel");
        cancelButton.setOnAction(ignoredEvent -> {
            cancelButton.setDisable(true);
            isCancelled.set(true);
        });
        showBar("Downloading ServerCraft " + update.version() + "\u2026", List.of(progressBar, cancelButton));
        backgroundTaskRunner.runInBackground(
                () -> updateService.downloadUpdate(update,
                        progress -> Platform.runLater(() -> progressBar.setProgress(progress)),
                        isCancelled::get),
                downloadResult -> {
                    if (isCancelled.get()) {
                        showOffer(update, describeUpdate(update));
                    } else if (downloadResult.isFailure()) {
                        showOffer(update, describeUpdate(update));
                        errorReporter.reportError(downloadResult.getError());
                    } else {
                        installUpdate(update, downloadResult.getValue());
                    }
                });
    }

    private void installUpdate(final AvailableUpdate update, final Path installerFile) {
        if (host.isServerBusy()) {
            showOffer(update, "ServerCraft " + update.version() + " is downloaded. Press Update again once the"
                    + " server has finished starting or stopping.");
            return;
        }
        if (update.installMethod() == InstallMethod.WINDOWS_INSTALLER && host.hasUnsavedInput()
                && !confirmClosing()) {
            showOffer(update, describeUpdate(update));
            return;
        }
        final ProgressBar progressBar = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
        progressBar.setPrefWidth(PROGRESS_BAR_WIDTH);
        showBar("Installing ServerCraft " + update.version() + "\u2026", List.of(progressBar));
        backgroundTaskRunner.runInBackground(
                () -> updateService.installUpdate(update, installerFile, true),
                installResult -> {
                    if (installResult.isFailure()) {
                        showOffer(update, describeUpdate(update));
                        errorReporter.reportError(installResult.getError());
                    } else if (installResult.getValue() == InstallOutcome.INSTALLS_AFTER_CLOSING) {
                        host.closeApplication();
                    } else {
                        showRestartOffer(update, "ServerCraft " + update.version()
                                + " is installed. Restart ServerCraft to use it. A running server keeps running.");
                    }
                });
    }

    private static boolean confirmClosing() {
        final ButtonType updateNow = new ButtonType("Update now", ButtonBar.ButtonData.OK_DONE);
        final ButtonType notYet = new ButtonType("Not yet", ButtonBar.ButtonData.CANCEL_CLOSE);
        final Alert closingDialog = new Alert(Alert.AlertType.CONFIRMATION,
                "Changes on this screen that you haven't saved are lost.", updateNow, notYet);
        closingDialog.setTitle("Update ServerCraft");
        closingDialog.setHeaderText("ServerCraft closes now to update.");
        return closingDialog.showAndWait().filter(answer -> answer == updateNow).isPresent();
    }

    private void showRestartOffer(final AvailableUpdate update, final String messageText) {
        final Button restartButton = new Button("Restart now");
        restartButton.getStyleClass().add("primary-button");
        restartButton.setOnAction(ignoredEvent -> restartApplication(update));
        showBar(messageText, List.of(restartButton));
    }

    private void restartApplication(final AvailableUpdate update) {
        if (host.isServerBusy()) {
            showRestartOffer(update, "The server is starting or stopping. Restart ServerCraft once that has"
                    + " finished.");
            return;
        }
        backgroundTaskRunner.runInBackground(updateService::reopenApplication, reopenResult -> {
            if (reopenResult.isFailure()) {
                errorReporter.reportError(reopenResult.getError());
                return;
            }
            host.closeApplication();
        });
    }

    private void showBar(final String messageText, final List<Node> actions) {
        releaseFocus();
        messageLabel.setText(messageText);
        actionsBox.getChildren().setAll(actions);
        barNode.setVisible(true);
    }

    /**
     * Call before a button in the bar goes away: JavaFX would pass its focus on to the
     * first field of the screen below, and scroll that screen up to it.
     */
    private void releaseFocus() {
        if (barNode.getScene() == null) {
            return;
        }
        for (Node node = barNode.getScene().getFocusOwner(); node != null; node = node.getParent()) {
            if (node == barNode) {
                barNode.getParent().requestFocus();
                return;
            }
        }
    }
}
