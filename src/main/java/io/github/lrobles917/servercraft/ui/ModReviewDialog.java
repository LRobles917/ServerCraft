package io.github.lrobles917.servercraft.ui;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import io.github.lrobles917.servercraft.pack.ModReview;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.SideSuggestion;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * Shows where each mod would go, with the reason, for the owner to confirm or change (#43).
 * The least certain ones come first. Cancelling gives no result, and nothing is saved.
 */
public final class ModReviewDialog extends Dialog<ModReviewDialog.Answer> {

    private static final double DIALOG_WIDTH = 640;
    private static final double ROW_HEIGHT = 52;
    private static final double MAXIMUM_LIST_HEIGHT = 340;
    /** From this many mods on, a search field helps. */
    private static final int SEARCHABLE_COUNT = 12;

    private final List<ModRow> modRows;
    private final Label countLabel = new Label();
    private final CheckBox copyCheckBox = new CheckBox();

    /**
     * @param sidesByProjectId the confirmed side for each mod, by project ID
     * @param keepsCopy        true to copy the server before it is changed
     */
    public record Answer(Map<Integer, ModSide> sidesByProjectId, boolean keepsCopy) {

        public Answer {
            sidesByProjectId = Map.copyOf(sidesByProjectId);
        }
    }

    /** The sides the owner can pick, in their words. A shaderpack is only in their game too. */
    private enum SideChoice {

        SERVER_AND_PLAYERS("Server and every player", ModSide.BOTH),
        ONLY_MY_GAME("Only in my game", ModSide.CLIENT),
        ONLY_THE_SERVER("Only on the server", ModSide.SERVER);

        private final String label;
        private final ModSide side;

        SideChoice(final String label, final ModSide side) {
            this.label = label;
            this.side = side;
        }

        static SideChoice findBySide(final ModSide side) {
            return switch (side) {
                case BOTH -> SERVER_AND_PLAYERS;
                case SERVER -> ONLY_THE_SERVER;
                case CLIENT, SHADERPACK -> ONLY_MY_GAME;
            };
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** A mod and what is chosen for it now. */
    private static final class ModRow {

        private final SideSuggestion suggestion;
        private SideChoice choice;

        ModRow(final SideSuggestion suggestion) {
            this.suggestion = suggestion;
            this.choice = SideChoice.findBySide(suggestion.side());
        }
    }

    /**
     * @param review      the mods, at least one
     * @param confirmText what the main button says
     * @param copySize    how much a copy of the server takes, to offer one first; empty when
     *                    there is nothing to copy
     * @param ownerWindow the window the dialog belongs to
     */
    public ModReviewDialog(
            final ModReview review,
            final String confirmText,
            final Optional<String> copySize,
            final Window ownerWindow) {
        Objects.requireNonNull(review, "review");
        this.modRows = review.suggestions().stream().map(ModRow::new).toList();
        initOwner(ownerWindow);
        setTitle(review.isForBuild() ? "Mods for the server" : "Mods you added");
        setHeaderText(review.isForBuild()
                ? "Which mods go on the server?"
                : "Where does each mod you added belong?");

        final Label introLabel = createNote("ServerCraft filled this in."
                + (review.suggestions().stream().anyMatch(suggestion -> suggestion.reason().isUncertain())
                        ? " Look at the ones marked \u26a0 first." : "")
                + " Mods that add blocks, items or mobs go on the server; shaders, minimaps and other mods that"
                + " only change what you see stay in your game.");
        final FilteredList<ModRow> shownRows = new FilteredList<>(FXCollections.observableList(modRows));
        final ListView<ModRow> modList = new ListView<>(shownRows);
        modList.setCellFactory(ignoredList -> new ModRowCell());
        modList.setFixedCellSize(ROW_HEIGHT);
        modList.setPrefHeight(Math.min(MAXIMUM_LIST_HEIGHT, modRows.size() * ROW_HEIGHT + 4));
        modList.getStyleClass().add("mod-review-list");
        modList.setAccessibleText("Mods and where each one goes");

        final VBox dialogContent = new VBox(10, introLabel);
        if (modRows.size() >= SEARCHABLE_COUNT) {
            final TextField searchField = new TextField();
            searchField.setPromptText("Search for a mod");
            searchField.textProperty().addListener((observable, previousText, newText) -> {
                final String wantedText = newText.trim().toLowerCase(Locale.ROOT);
                shownRows.setPredicate(modRow -> modRow.suggestion.mod().displayName()
                        .toLowerCase(Locale.ROOT).contains(wantedText));
            });
            dialogContent.getChildren().add(searchField);
        }
        countLabel.getStyleClass().add("field-label");
        dialogContent.getChildren().addAll(modList, countLabel);
        if (copySize.isPresent()) {
            copyCheckBox.setText("Keep a copy of the server first (" + copySize.get() + ")");
            copyCheckBox.setSelected(true);
            dialogContent.getChildren().addAll(copyCheckBox, createNote("New mods can change a world for good,"
                    + " and the server's configs go back to your instance's. The copy shows up under All servers."));
        }
        dialogContent.setPrefWidth(DIALOG_WIDTH);
        getDialogPane().setContent(dialogContent);
        getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        showCounts();

        final ButtonType confirmButtonType = new ButtonType(confirmText, ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(confirmButtonType, ButtonType.CANCEL);
        setResultConverter(pressedButton -> pressedButton == confirmButtonType
                ? new Answer(getChosenSides(), copyCheckBox.isSelected())
                : null);
    }

    private void showCounts() {
        final long serverCount = modRows.stream().filter(modRow -> modRow.choice.side.isOnServer()).count();
        countLabel.setText(serverCount + " on the server \u00b7 " + (modRows.size() - serverCount)
                + " only in your game");
    }

    private Map<Integer, ModSide> getChosenSides() {
        final Map<Integer, ModSide> chosenSides = new LinkedHashMap<>();
        modRows.forEach(modRow -> chosenSides.put(modRow.suggestion.mod().projectId(), modRow.choice.side));
        return chosenSides;
    }

    private static Label createNote(final String noteText) {
        final Label noteLabel = new Label(noteText);
        noteLabel.getStyleClass().add("field-note");
        noteLabel.setWrapText(true);
        noteLabel.setPrefWidth(DIALOG_WIDTH);
        noteLabel.setMinHeight(Region.USE_PREF_SIZE);
        return noteLabel;
    }

    /** One mod: its name, the reason, and the choice. Cells are reused while scrolling. */
    private final class ModRowCell extends ListCell<ModRow> {

        private final Label nameLabel = new Label();
        private final Label reasonLabel = new Label();
        private final ComboBox<SideChoice> choiceBox = new ComboBox<>();
        private final Node rowNode;
        private boolean isBeingFilled;

        ModRowCell() {
            nameLabel.getStyleClass().add("field-label");
            final VBox textBox = new VBox(1, nameLabel, reasonLabel);
            textBox.setAlignment(Pos.CENTER_LEFT);
            // Long names are cut short rather than pushing the choice out of the list.
            textBox.setMinWidth(0);
            HBox.setHgrow(textBox, Priority.ALWAYS);
            choiceBox.getItems().setAll(SideChoice.values());
            choiceBox.setMinWidth(210);
            choiceBox.setPrefWidth(210);
            choiceBox.valueProperty().addListener((observable, previousChoice, newChoice) -> {
                if (!isBeingFilled && getItem() != null && newChoice != null) {
                    getItem().choice = newChoice;
                    showReason(getItem());
                    showCounts();
                }
            });
            final HBox rowBox = new HBox(12, textBox, choiceBox);
            rowBox.setAlignment(Pos.CENTER_LEFT);
            rowBox.setMinWidth(0);
            rowBox.setPrefWidth(0);
            this.rowNode = rowBox;
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        @Override
        protected void updateItem(final ModRow modRow, final boolean isEmptyCell) {
            super.updateItem(modRow, isEmptyCell);
            if (isEmptyCell || modRow == null) {
                setGraphic(null);
                return;
            }
            isBeingFilled = true;
            choiceBox.setValue(modRow.choice);
            isBeingFilled = false;
            choiceBox.setAccessibleText("Where " + modRow.suggestion.mod().displayName() + " goes");
            nameLabel.setText(modRow.suggestion.mod().displayName());
            showReason(modRow);
            setGraphic(rowNode);
        }

        private void showReason(final ModRow modRow) {
            final boolean isChanged = modRow.choice != SideChoice.findBySide(modRow.suggestion.side());
            final boolean isUncertain = !isChanged && modRow.suggestion.reason().isUncertain();
            reasonLabel.setText(isChanged ? "You changed this"
                    : (isUncertain ? "\u26a0 " : "") + modRow.suggestion.reason().getDescription());
            reasonLabel.getStyleClass().removeAll("field-note", "check-problem");
            reasonLabel.getStyleClass().add(isUncertain ? "check-problem" : "field-note");
        }
    }
}
