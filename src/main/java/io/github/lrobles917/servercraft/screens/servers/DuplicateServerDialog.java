package io.github.lrobles917.servercraft.screens.servers;

import java.util.Optional;

import javafx.beans.binding.Bindings;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * Asks what a server's copy is called, and whether it gets a copy of the world.
 */
final class DuplicateServerDialog extends Dialog<DuplicateServerDialog.Answer> {

    /**
     * @param name          the copy's name
     * @param includesWorld true to copy the world too
     */
    record Answer(String name, boolean includesWorld) {
    }

    /**
     * @param serverName    the server to copy
     * @param suggestedName a free name for the copy
     * @param worldSize     how big its files are, or empty when it has none
     * @param ownerWindow   the window the dialog belongs to
     */
    DuplicateServerDialog(
            final String serverName,
            final String suggestedName,
            final Optional<String> worldSize,
            final Window ownerWindow) {
        initOwner(ownerWindow);
        setTitle("Duplicate a server");
        setHeaderText("Duplicate " + serverName);
        final Label nameLabel = new Label("Name of the copy");
        nameLabel.getStyleClass().add("field-label");
        final TextField nameField = new TextField(suggestedName);
        nameField.setPrefWidth(380);
        final CheckBox worldCheckBox = new CheckBox(
                "Copy the world too" + worldSize.map(size -> " (" + size + ")").orElse(""));
        worldCheckBox.setSelected(worldSize.isPresent());
        worldCheckBox.setDisable(worldSize.isEmpty());
        final Label worldNote = new Label("Without it, the copy starts with a new world.");
        worldNote.getStyleClass().add("field-note");
        getDialogPane().setContent(new VBox(8, nameLabel, nameField, worldCheckBox, worldNote));

        final ButtonType duplicateButtonType = new ButtonType("Duplicate", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(duplicateButtonType, ButtonType.CANCEL);
        getDialogPane().lookupButton(duplicateButtonType).disableProperty().bind(Bindings.createBooleanBinding(
                () -> nameField.getText().isBlank(), nameField.textProperty()));
        setResultConverter(pressedButton -> pressedButton == duplicateButtonType
                ? new Answer(nameField.getText().trim(), worldCheckBox.isSelected())
                : null);
    }
}
