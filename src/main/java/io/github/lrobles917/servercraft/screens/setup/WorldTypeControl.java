package io.github.lrobles917.servercraft.screens.setup;

import java.util.List;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.settings.WorldType;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * The setup screen's world type choice: a list with the pack's own types first, then the
 * ones every Minecraft server has, and last a field for any other mod's type, named by
 * its ID.
 */
public final class WorldTypeControl {

    private static final String TYPED_ID_CHOICE = "Another type\u2026";
    private static final String TYPED_ID_NOTE = "The ID its mod's page gives, such as the_vault:sky_vaults";

    private final List<WorldType> offeredTypes;
    private final ComboBox<String> choiceBox = new ComboBox<>();
    private final TextField typeIdField = new TextField();
    private final Label descriptionLabel = new Label();
    private final VBox rootNode;

    /**
     * @param offeredTypes the types to list, in order
     * @param currentType  the type to start on; one that isn't listed fills the ID field
     */
    public WorldTypeControl(final List<WorldType> offeredTypes, final WorldType currentType) {
        this.offeredTypes = List.copyOf(offeredTypes);
        Objects.requireNonNull(currentType, "currentType");
        this.offeredTypes.forEach(offeredType -> choiceBox.getItems().add(offeredType.displayName()));
        choiceBox.getItems().add(TYPED_ID_CHOICE);
        choiceBox.setPrefWidth(200);

        typeIdField.setPromptText("mod:type");
        typeIdField.managedProperty().bind(typeIdField.visibleProperty());
        HBox.setHgrow(typeIdField, Priority.ALWAYS);
        descriptionLabel.getStyleClass().add("field-note");
        choiceBox.getSelectionModel().selectedIndexProperty().addListener(
                (observable, previousIndex, newIndex) -> showChoice());

        final int currentIndex = this.offeredTypes.indexOf(currentType);
        if (currentIndex < 0) {
            typeIdField.setText(currentType.settingsName());
        }
        choiceBox.getSelectionModel().select(currentIndex < 0 ? this.offeredTypes.size() : currentIndex);

        final HBox choiceRow = new HBox(10, choiceBox, typeIdField);
        choiceRow.setAlignment(Pos.CENTER_LEFT);
        this.rootNode = new VBox(6, choiceRow, descriptionLabel);
    }

    /**
     * @return the control's nodes, for the setup screen's server section
     */
    public Node getRootNode() {
        return rootNode;
    }

    /**
     * @return the chosen world type, or a readable error when the typed ID can't be one
     */
    public OperationResult<WorldType> getChosenWorldType() {
        if (!isTypedIdChosen()) {
            return OperationResult.success(offeredTypes.get(choiceBox.getSelectionModel().getSelectedIndex()));
        }
        final String typedId = typeIdField.getText().trim();
        return WorldType.parse(typedId)
                .map(OperationResult::success)
                .orElseGet(() -> OperationResult.failure(new UserFacingError(
                        "World type not recognised",
                        typedId.isEmpty() ? "No world type ID was typed." : "\"" + typedId + "\" is not a world type ID.",
                        "",
                        "Type it as mod:type in lowercase, such as the_vault:sky_vaults,"
                                + " or choose one from the list.")));
    }

    private boolean isTypedIdChosen() {
        return choiceBox.getSelectionModel().getSelectedIndex() >= offeredTypes.size();
    }

    private void showChoice() {
        final boolean isTypedId = isTypedIdChosen();
        typeIdField.setVisible(isTypedId);
        descriptionLabel.setText(isTypedId
                ? TYPED_ID_NOTE
                : offeredTypes.get(choiceBox.getSelectionModel().getSelectedIndex()).description());
    }
}
