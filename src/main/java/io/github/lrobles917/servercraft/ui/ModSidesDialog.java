package io.github.lrobles917.servercraft.ui;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * Asks where each added mod ServerCraft doesn't know belongs. Nothing is chosen in
 * advance and Save waits for every answer, because a wrong side either crashes the
 * server or keeps players out. The result is the side for each CurseForge project ID;
 * cancelling gives no result.
 */
public final class ModSidesDialog extends Dialog<Map<Integer, ModSide>> {

    private static final double DIALOG_WIDTH = 600;
    /** A little narrower than the dialog, for its padding and the list's scroll bar. */
    private static final double LIST_WIDTH = 560;
    private static final double MAXIMUM_LIST_HEIGHT = 300;

    private final Map<Integer, ComboBox<SideChoice>> choiceBoxes = new LinkedHashMap<>();

    /**
     * The sides the owner can pick, in their words. A shaderpack is not listed apart: it
     * stays off the server just like any other mod that is only in the owner's game.
     */
    private enum SideChoice {

        ONLY_MY_GAME("Only in my game", ModSide.CLIENT),
        SERVER_AND_PLAYERS("Server and every player", ModSide.BOTH),
        ONLY_THE_SERVER("Only on the server", ModSide.SERVER);

        private final String label;
        private final ModSide side;

        SideChoice(final String label, final ModSide side) {
            this.label = label;
            this.side = side;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * A column whose preferred height allows for text wrapping at a known width. A dialog
     * asks for the height without giving a width, so a plain VBox answers as if no text
     * wrapped, and the window opens too short to show every mod.
     */
    private static final class WrappingColumn extends VBox {

        private final double wrapWidth;

        WrappingColumn(final double spacing, final double wrapWidth, final Node... children) {
            super(spacing, children);
            this.wrapWidth = wrapWidth;
        }

        @Override
        protected double computePrefHeight(final double width) {
            return super.computePrefHeight(width < 0 ? wrapWidth : width);
        }
    }

    /**
     * @param unknownMods  the mods to ask about, at least one
     * @param answersFile  where the answers are kept, shown so they can be changed later
     * @param ownerWindow  the window the dialog belongs to
     */
    public ModSidesDialog(final List<ModReference> unknownMods, final Path answersFile, final Window ownerWindow) {
        Objects.requireNonNull(unknownMods, "unknownMods");
        Objects.requireNonNull(answersFile, "answersFile");
        initOwner(ownerWindow);
        setTitle("Mods you added");
        setHeaderText("Where does each mod you added belong?");

        final VBox modRows = new WrappingColumn(8, LIST_WIDTH);
        unknownMods.forEach(unknownMod -> modRows.getChildren().add(createModRow(unknownMod)));
        final ScrollPane modList = new ScrollPane(modRows);
        modList.setFitToWidth(true);
        modList.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        modList.setMaxHeight(MAXIMUM_LIST_HEIGHT);
        modList.getStyleClass().add("mod-sides-list");

        final VBox dialogContent = new WrappingColumn(12, DIALOG_WIDTH,
                createNote("Only in my game: shaders, minimaps, tooltips and other mods that change what"
                        + " you see. If you're not sure, this is usually right."),
                createNote("Server and every player: mods that add blocks, items or mobs, or change the"
                        + " rules. Everyone who joins has to install them too."),
                modList,
                createNote("To be asked again later, delete " + answersFile + "."));
        dialogContent.setPrefWidth(DIALOG_WIDTH);
        getDialogPane().setContent(dialogContent);
        // Otherwise the dialog shrinks to its minimum height, which cuts the texts short.
        getDialogPane().setMinHeight(Region.USE_PREF_SIZE);

        final ButtonType saveButtonType = new ButtonType("Save and continue", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(saveButtonType, ButtonType.CANCEL);
        getDialogPane().lookupButton(saveButtonType).disableProperty().bind(createUnansweredBinding());
        setResultConverter(pressedButton -> pressedButton == saveButtonType ? getChosenSides() : null);
    }

    private HBox createModRow(final ModReference unknownMod) {
        final Label nameLabel = new Label(unknownMod.displayName());
        nameLabel.getStyleClass().add("field-label");
        nameLabel.setWrapText(true);
        nameLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(nameLabel, Priority.ALWAYS);
        final ComboBox<SideChoice> choiceBox = new ComboBox<>();
        choiceBox.getItems().setAll(SideChoice.values());
        choiceBox.setPromptText("Choose\u2026");
        choiceBox.setPrefWidth(230);
        choiceBox.setMinWidth(230);
        choiceBox.setAccessibleText("Where " + unknownMod.displayName() + " belongs");
        choiceBoxes.put(unknownMod.projectId(), choiceBox);
        final HBox modRow = new HBox(12, nameLabel, choiceBox);
        modRow.setAlignment(Pos.CENTER_LEFT);
        return modRow;
    }

    private BooleanBinding createUnansweredBinding() {
        return Bindings.createBooleanBinding(
                () -> choiceBoxes.values().stream().anyMatch(choiceBox -> choiceBox.getValue() == null),
                choiceBoxes.values().stream().map(ComboBox::valueProperty).toArray(ObservableValue[]::new));
    }

    private Map<Integer, ModSide> getChosenSides() {
        final Map<Integer, ModSide> chosenSides = new LinkedHashMap<>();
        choiceBoxes.forEach((projectId, choiceBox) -> chosenSides.put(projectId, choiceBox.getValue().side));
        return chosenSides;
    }

    private static Label createNote(final String noteText) {
        final Label noteLabel = new Label(noteText);
        noteLabel.getStyleClass().add("field-note");
        noteLabel.setWrapText(true);
        return noteLabel;
    }
}
