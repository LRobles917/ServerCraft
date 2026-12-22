package io.github.lrobles917.servercraft.screens.server;

import java.util.Objects;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import javafx.util.StringConverter;

/**
 * The server screen's RAM control (#10): a slider and a GB field preset to the amount
 * Start would use, a line saying where it came from with a "Use suggested" link, and
 * live warnings (more than is free, or below 6 GB). Read-only while the server runs or
 * while {@code SERVERCRAFT_MEMORY} decides. Changes are saved shortly after the owner
 * stops adjusting; all reading and writing goes through {@link ServerMemoryService}
 * off the UI thread.
 */
public final class MemoryControl {

    private static final int SLIDER_MINIMUM_GIGABYTES = 4;
    private static final int SLIDER_MAXIMUM_GIGABYTES = 16;
    private static final Duration SAVE_DELAY = Duration.millis(600);

    private final ServerMemoryService memoryService;
    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;

    private final Slider amountSlider =
            new Slider(SLIDER_MINIMUM_GIGABYTES, SLIDER_MAXIMUM_GIGABYTES, 8);
    private final SpinnerValueFactory.IntegerSpinnerValueFactory amountValues =
            new SpinnerValueFactory.IntegerSpinnerValueFactory(
                    1, MemoryAllocationService.LARGEST_ALLOWED_GIGABYTES, 8);
    private final Spinner<Integer> amountField = new Spinner<>(amountValues);
    private final Label reasonLabel = new Label("");
    private final Hyperlink useSuggestedLink = new Hyperlink("Use suggested");
    private final Label noteLabel = new Label("");
    private final Label concernLabel = new Label("");
    private final PauseTransition saveDelay = new PauseTransition(SAVE_DELAY);
    private final VBox rootNode;

    private boolean isShowingAmount;
    private boolean isServerActive;
    private Optional<MemoryControlState> shownState = Optional.empty();
    private Optional<Integer> pendingGigabytes = Optional.empty();

    /**
     * @param memoryService        reads and saves the amount
     * @param backgroundTaskRunner runs that work off the UI thread
     * @param errorReporter        where a failed read or save is reported
     */
    public MemoryControl(
            final ServerMemoryService memoryService,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter) {
        this.memoryService = Objects.requireNonNull(memoryService, "memoryService");
        this.backgroundTaskRunner = Objects.requireNonNull(backgroundTaskRunner, "backgroundTaskRunner");
        this.errorReporter = Objects.requireNonNull(errorReporter, "errorReporter");
        this.rootNode = createRootNode();
    }

    /**
     * @return the control's nodes, for the server screen's RAM card
     */
    public Node getRootNode() {
        return rootNode;
    }

    /**
     * Reloads the amount, its reason and the warnings, unless the owner is adjusting
     * it right now. Call on the UI thread.
     */
    public void refresh() {
        backgroundTaskRunner.runInBackground(memoryService::loadMemoryControlState, stateResult -> {
            if (stateResult.isFailure()) {
                errorReporter.reportError(stateResult.getError());
                return;
            }
            if (!isOwnerAdjusting()) {
                showState(stateResult.getValue());
            }
        });
    }

    /**
     * @param serverIsActive true while the server runs or starts: the control is then
     *                       read-only, and a change applies after a restart
     */
    public void setServerActive(final boolean serverIsActive) {
        if (isServerActive == serverIsActive) {
            return;
        }
        isServerActive = serverIsActive;
        updateEditability();
        if (!serverIsActive) {
            refresh();
        }
    }

    /**
     * Start calls this first, so an amount the owner set a moment ago is not lost to
     * the save delay.
     *
     * @return the amount still waiting to be saved, if any; the wait is cancelled
     */
    public Optional<Integer> takePendingChoice() {
        saveDelay.stop();
        final Optional<Integer> pendingChoice = pendingGigabytes;
        pendingGigabytes = Optional.empty();
        return pendingChoice;
    }

    private VBox createRootNode() {
        amountSlider.setShowTickLabels(true);
        amountSlider.setShowTickMarks(true);
        amountSlider.setMajorTickUnit(2);
        amountSlider.setMinorTickCount(1);
        amountSlider.setSnapToTicks(true);
        amountSlider.setBlockIncrement(1);
        HBox.setHgrow(amountSlider, Priority.ALWAYS);
        amountSlider.valueProperty().addListener((observable, previousValue, newValue) -> {
            if (!isShowingAmount) {
                onAmountAdjusted((int) Math.round(newValue.doubleValue()));
            }
        });

        amountField.setEditable(true);
        amountField.setPrefWidth(90);
        amountValues.setConverter(new StringConverter<>() {
            @Override
            public String toString(final Integer gigabytes) {
                return gigabytes == null ? "" : gigabytes.toString();
            }

            @Override
            public Integer fromString(final String typedText) {
                // Anything that is not an amount keeps the current value.
                return MemoryAllocationService.parseGigabytes(typedText == null ? "" : typedText)
                        .stream().boxed().findFirst().orElse(amountValues.getValue());
            }
        });
        amountValues.valueProperty().addListener((observable, previousValue, newValue) -> {
            if (!isShowingAmount && newValue != null) {
                onAmountAdjusted(newValue);
            }
        });
        amountField.getEditor().focusedProperty().addListener((observable, wasFocused, isFocused) -> {
            if (!isFocused) {
                commitTypedAmount();
            }
        });
        amountField.getEditor().setOnAction(ignoredEvent -> commitTypedAmount());

        final Label unitLabel = new Label("GB");
        unitLabel.getStyleClass().add("field-label");
        final HBox amountRow = new HBox(12, amountSlider, amountField, unitLabel);
        amountRow.setAlignment(Pos.CENTER_LEFT);

        reasonLabel.getStyleClass().add("field-note");
        useSuggestedLink.getStyleClass().add("web-link");
        useSuggestedLink.setOnAction(ignoredEvent -> {
            useSuggestedLink.setVisited(false);
            saveDelay.stop();
            pendingGigabytes = Optional.empty();
            saveChoice(Optional.empty());
        });
        useSuggestedLink.managedProperty().bind(useSuggestedLink.visibleProperty());
        useSuggestedLink.setVisible(false);
        final HBox reasonRow = new HBox(10, reasonLabel, useSuggestedLink);
        reasonRow.setAlignment(Pos.BASELINE_LEFT);

        noteLabel.getStyleClass().add("field-note");
        noteLabel.setWrapText(true);
        noteLabel.managedProperty().bind(noteLabel.visibleProperty());
        noteLabel.setVisible(false);
        concernLabel.getStyleClass().add("check-problem");
        concernLabel.setWrapText(true);
        concernLabel.setMaxWidth(Double.MAX_VALUE);
        concernLabel.managedProperty().bind(concernLabel.visibleProperty());
        concernLabel.setVisible(false);

        saveDelay.setOnFinished(ignoredEvent -> {
            final Optional<Integer> choiceToSave = pendingGigabytes;
            pendingGigabytes = Optional.empty();
            if (choiceToSave.isPresent()) {
                saveChoice(choiceToSave);
            }
        });
        return new VBox(6, amountRow, reasonRow, noteLabel, concernLabel);
    }

    private void commitTypedAmount() {
        try {
            amountField.commitValue();
        } catch (final RuntimeException unparsableText) {
            // The converter keeps the current value; nothing else to do.
        }
        // Platform.runLater: let the spinner finish its own commit first.
        Platform.runLater(() -> amountField.getEditor().setText(String.valueOf(amountValues.getValue())));
    }

    private void onAmountAdjusted(final int gigabytes) {
        showAmount(gigabytes);
        reasonLabel.setText("Chosen by you");
        useSuggestedLink.setVisible(true);
        pendingGigabytes = Optional.of(gigabytes);
        saveDelay.playFromStart();
        showConcernsFor(gigabytes);
    }

    private void saveChoice(final Optional<Integer> chosenGigabytes) {
        backgroundTaskRunner.runInBackground(() -> memoryService.saveMemoryChoice(chosenGigabytes), saveResult -> {
            if (saveResult.isFailure()) {
                errorReporter.reportError(saveResult.getError());
            }
            refresh();
        });
    }

    private boolean isOwnerAdjusting() {
        return saveDelay.getStatus() == Animation.Status.RUNNING
                || amountSlider.isValueChanging()
                || amountField.getEditor().isFocused();
    }

    private void showState(final MemoryControlState state) {
        shownState = Optional.of(state);
        showAmount(state.gigabytes());
        reasonLabel.setText(state.reasonText());
        useSuggestedLink.setVisible(state.isChosenByOwner());
        showConcerns(String.join(" ", state.concernMessages()));
        updateEditability();
    }

    private void showAmount(final int gigabytes) {
        isShowingAmount = true;
        try {
            amountSlider.setValue(Math.clamp(gigabytes, SLIDER_MINIMUM_GIGABYTES, SLIDER_MAXIMUM_GIGABYTES));
            amountValues.setValue(gigabytes);
        } finally {
            isShowingAmount = false;
        }
    }

    private void showConcernsFor(final int gigabytes) {
        backgroundTaskRunner.runInBackground(
                () -> OperationResult.success(String.join(" ", memoryService.findConcernMessages(gigabytes))),
                concernResult -> {
                    if (concernResult.isSuccess() && Objects.equals(amountValues.getValue(), gigabytes)) {
                        showConcerns(concernResult.getValue());
                    }
                });
    }

    private void showConcerns(final String concernText) {
        concernLabel.setText(concernText.isBlank() ? "" : "\u26a0 " + concernText);
        concernLabel.setVisible(!concernText.isBlank());
    }

    private void updateEditability() {
        final boolean isLockedByEnvironment = shownState.map(MemoryControlState::isLockedByEnvironment).orElse(false);
        final boolean isLocked = isServerActive || isLockedByEnvironment;
        amountSlider.setDisable(isLocked);
        amountField.setDisable(isLocked);
        useSuggestedLink.setDisable(isLocked);
        if (isLockedByEnvironment) {
            noteLabel.setText("Set by SERVERCRAFT_MEMORY. Unset it to choose the amount here.");
        } else if (isServerActive) {
            noteLabel.setText("Read-only while the server runs. Stop it to change the amount;"
                    + " the new amount applies at the next Start.");
        }
        noteLabel.setVisible(isLocked);
    }
}
