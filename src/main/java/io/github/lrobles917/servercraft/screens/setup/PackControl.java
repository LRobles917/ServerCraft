package io.github.lrobles917.servercraft.screens.setup;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.DirectoryChooser;

/**
 * The setup screen's pack choice (#41): a list with the built-in pack and every
 * CurseForge instance found on this PC, and a button for an instance kept anywhere else.
 */
public final class PackControl {

    private final ComboBox<PackChoice> choiceBox = new ComboBox<>();
    private final Button browseButton = new Button("Other folder\u2026");
    private final HBox rootNode;

    /**
     * @param currentChoice   the pack to start on, the only one listed until
     *                        {@link #showChoices}
     * @param onChoiceChanged runs whenever another pack is chosen
     */
    public PackControl(final PackChoice currentChoice, final Runnable onChoiceChanged) {
        Objects.requireNonNull(currentChoice, "currentChoice");
        Objects.requireNonNull(onChoiceChanged, "onChoiceChanged");
        choiceBox.setCellFactory(ignoredList -> new PackChoiceCell());
        choiceBox.setButtonCell(new PackChoiceCell());
        choiceBox.setAccessibleText("Pack");
        choiceBox.setMaxWidth(Double.MAX_VALUE);
        // Otherwise a long pack name decides the width, and pushes the button off the form.
        choiceBox.setPrefWidth(0);
        HBox.setHgrow(choiceBox, Priority.ALWAYS);
        choiceBox.getItems().add(currentChoice);
        choiceBox.setValue(currentChoice);
        choiceBox.valueProperty().addListener((observable, previousChoice, newChoice) -> {
            if (newChoice != null && previousChoice != null
                    && !newChoice.instanceDirectory().equals(previousChoice.instanceDirectory())) {
                onChoiceChanged.run();
            }
        });
        browseButton.setMinWidth(Button.USE_PREF_SIZE);
        browseButton.setOnAction(ignoredEvent -> chooseFolder());
        this.rootNode = new HBox(8, choiceBox, browseButton);
    }

    /**
     * @return the control's nodes, for the setup screen's pack section
     */
    public Node getRootNode() {
        return rootNode;
    }

    /**
     * @return the CurseForge instance chosen, or empty for the built-in pack
     */
    public Optional<Path> getChosenInstanceDirectory() {
        return choiceBox.getValue().instanceDirectory();
    }

    /**
     * Fills the list, keeping the chosen pack chosen even when it isn't in it.
     *
     * @param foundChoices the packs to list, in order
     */
    public void showChoices(final List<PackChoice> foundChoices) {
        final PackChoice chosen = choiceBox.getValue();
        final List<PackChoice> choices = new ArrayList<>(foundChoices);
        final Optional<PackChoice> sameChoice = findChoice(choices, chosen.instanceDirectory());
        if (sameChoice.isEmpty()) {
            choices.add(chosen);
        }
        // Replaced one by one, never cleared: an empty list would drop the choice.
        choiceBox.getItems().addAll(choices);
        choiceBox.setValue(sameChoice.orElse(chosen));
        choiceBox.getItems().remove(0, choiceBox.getItems().size() - choices.size());
        choiceBox.setValue(sameChoice.orElse(chosen));
    }

    private void chooseFolder() {
        final DirectoryChooser folderChooser = new DirectoryChooser();
        folderChooser.setTitle("Choose the pack's CurseForge instance folder");
        getChosenInstanceDirectory()
                .map(Path::getParent)
                .filter(Files::isDirectory)
                .ifPresent(folder -> folderChooser.setInitialDirectory(folder.toFile()));
        final File chosenFolder = folderChooser.showDialog(browseButton.getScene().getWindow());
        if (chosenFolder == null) {
            return;
        }
        final Optional<Path> chosenDirectory = Optional.of(chosenFolder.toPath().toAbsolutePath());
        choiceBox.setValue(findChoice(choiceBox.getItems(), chosenDirectory).orElseGet(() -> {
            final PackChoice newChoice = new PackChoice(chosenDirectory, chosenFolder.getName());
            choiceBox.getItems().add(newChoice);
            return newChoice;
        }));
    }

    private static Optional<PackChoice> findChoice(
            final List<PackChoice> choices, final Optional<Path> instanceDirectory) {
        return choices.stream()
                .filter(choice -> choice.instanceDirectory().equals(instanceDirectory))
                .findFirst();
    }

    /** Shows a pack by its label. */
    private static final class PackChoiceCell extends ListCell<PackChoice> {

        @Override
        protected void updateItem(final PackChoice choice, final boolean isEmptyCell) {
            super.updateItem(choice, isEmptyCell);
            setText(isEmptyCell || choice == null ? null : choice.label());
        }
    }
}
