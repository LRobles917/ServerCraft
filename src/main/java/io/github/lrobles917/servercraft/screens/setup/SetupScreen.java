package io.github.lrobles917.servercraft.screens.setup;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Screen;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.SettingsFileService;
import io.github.lrobles917.servercraft.settings.TunnelAddresses;
import io.github.lrobles917.servercraft.settings.WorldType;
import io.github.lrobles917.servercraft.ui.ThemeSwitcher;
import io.github.lrobles917.servercraft.ui.UpdateControl;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;

/**
 * The setup screen, shown on first run and from the server screen's Settings button.
 * Four sections: the user's own CurseForge API key; the server's name in the server
 * list and its world type (Sky Vaults by default); who can join (whitelist and
 * operators); and, optionally, play over the internet through playit.gg tunnels (#8):
 * the agent's secret key and the game and voice chat addresses. A collapsed Advanced
 * section takes the owner's optional CurseForge
 * instance folder, with a Browse button and a line saying what the folder holds. Last
 * comes ServerCraft's own version and its updates, which apply at once, not on Save.
 * Saving asks about added mods ServerCraft doesn't know ({@link ModSidesDialog}), then
 * runs {@link SetupService}, which writes {@code server.json}, the {@code .env}
 * once, and the generated compose.yaml.
 */
public final class SetupScreen extends Screen {

    private static final String CHECK_PENDING_STYLE = "check-pending";
    private static final String CHECK_FOUND_STYLE = "check-found";
    private static final String CHECK_PROBLEM_STYLE = "check-problem";

    private final AppPathsService appPaths;
    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;
    private final Consumer<String> onSaved;
    private final Consumer<String> webPageOpener;
    private final ThemeSwitcher themeSwitcher;
    private final UpdateControl updateControl;
    private final SetupService setupService;

    private final PasswordField apiKeyField = new PasswordField();
    private final TextField motdField = new TextField();
    private final ToggleGroup worldTypeGroup = new ToggleGroup();
    private final TextArea whitelistField = new TextArea();
    private final TextArea operatorsField = new TextArea();
    private final TextField instanceDirectoryField = new TextField();
    private final PasswordField playitKeyField = new PasswordField();
    private final CheckBox removePlayitKeyCheckBox = new CheckBox("Turn the tunnel off and forget the key");
    private final TextField gameTunnelField = new TextField();
    private final TextField voiceTunnelField = new TextField();
    private final Label instanceCheckLabel = new Label();

    private String lastCheckedInstanceText = "";

    /**
     * @param appPaths             the per-OS paths the setup saves into
     * @param backgroundTaskRunner runs the save and the folder check off the UI thread
     * @param errorReporter        where a failed save is reported
     * @param themeSwitcher        makes the moon/sun theme button in the header
     * @param updateControl        makes the Updates section
     * @param onSaved              receives the one-line confirmation, then the window
     *                             switches to the server screen
     * @param webPageOpener        opens a web address in the user's default browser
     */
    public SetupScreen(
            final AppPathsService appPaths,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter,
            final ThemeSwitcher themeSwitcher,
            final UpdateControl updateControl,
            final Consumer<String> onSaved,
            final Consumer<String> webPageOpener) {
        super("Setup");
        this.appPaths = appPaths;
        this.backgroundTaskRunner = backgroundTaskRunner;
        this.errorReporter = errorReporter;
        this.onSaved = onSaved;
        this.webPageOpener = webPageOpener;
        this.themeSwitcher = themeSwitcher;
        this.updateControl = updateControl;
        this.setupService = new SetupService(appPaths, isLinux());
    }

    @Override
    protected Parent createRootNode() {
        final ServerSettings currentSettings = new SettingsFileService()
                .readSettings(appPaths.getConfigDirectory().resolve("server.json"))
                .getValue();
        final OperationResult<String> storedKeyResult = new EnvFileService()
                .readCurseForgeApiKey(appPaths.getDataDirectory().resolve(".env"));
        final boolean isKeyStored = storedKeyResult.isSuccess()
                && !storedKeyResult.getValue().isBlank();

        final Label titleLabel = new Label("Set up your server");
        titleLabel.getStyleClass().add("screen-title");
        final Label subtitleLabel = new Label(
                "You can change these later from Settings on the server screen.");
        subtitleLabel.getStyleClass().add("screen-subtitle");
        subtitleLabel.setWrapText(true);
        final Region titleSpacer = new Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);
        final HBox titleRow = new HBox(8, titleLabel, titleSpacer, themeSwitcher.createToggleButton());
        titleRow.setAlignment(Pos.CENTER_LEFT);
        final VBox headerBox = new VBox(4, titleRow, subtitleLabel);

        final Button saveButton = new Button("Save and continue");
        saveButton.getStyleClass().add("primary-button");
        saveButton.setDefaultButton(true);
        saveButton.setOnAction(ignoredEvent -> saveSetup(currentSettings));
        final HBox footerColumn = new HBox(saveButton);
        footerColumn.setAlignment(Pos.CENTER_RIGHT);
        footerColumn.setMaxWidth(640);
        final StackPane footerBar = new StackPane(footerColumn);
        footerBar.getStyleClass().add("setup-footer");

        final VBox columnBox = new VBox(
                headerBox,
                createKeySection(isKeyStored),
                createServerSection(currentSettings),
                createPlayersSection(currentSettings),
                createInternetSection(currentSettings, setupService.isPlayitKeyStored()),
                createAdvancedSection(currentSettings),
                createSectionCard("UPDATES", updateControl.createSettingsContent()));
        columnBox.getStyleClass().add("setup-column");
        columnBox.setMaxWidth(640);

        final StackPane centeringPane = new StackPane(columnBox);
        centeringPane.setAlignment(Pos.TOP_CENTER);
        centeringPane.getStyleClass().add("screen-root");

        final ScrollPane scrollPane = new ScrollPane(centeringPane);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("setup-scroll");

        if (!instanceDirectoryField.getText().isBlank()) {
            checkInstanceFolder();
        }
        // Save stays visible at the bottom however short the window is; the form scrolls.
        final BorderPane screenPane = new BorderPane(scrollPane);
        screenPane.setBottom(footerBar);
        return screenPane;
    }

    private VBox createKeySection(final boolean isKeyStored) {
        apiKeyField.setPromptText(isKeyStored ? "Stored. Leave empty to keep it" : "Paste your key");
        final Hyperlink apiKeysLink = new Hyperlink("Get a key on the CurseForge console \u2197");
        apiKeysLink.getStyleClass().add("web-link");
        apiKeysLink.setOnAction(ignoredEvent -> {
            webPageOpener.accept(SetupService.CURSEFORGE_API_KEYS_URL);
            apiKeysLink.setVisited(false);
        });
        final Label keyNote = new Label(isKeyStored
                ? "A key is already stored in the server's .env. Type here only to replace it."
                : "Your own key, used to download the pack's server files.");
        keyNote.getStyleClass().add("field-note");
        final FlowPane keyNoteRow = new FlowPane(8, 0, keyNote, apiKeysLink);
        keyNoteRow.setAlignment(Pos.BASELINE_LEFT);
        return createSectionCard("1 \u00b7 CURSEFORGE KEY",
                createFieldLabel("API key"),
                apiKeyField,
                keyNoteRow);
    }

    private VBox createServerSection(final ServerSettings currentSettings) {
        motdField.setText(currentSettings.motd());
        motdField.setPromptText("The server's name in the server list");

        final ToggleButton skyVaultsButton = createWorldTypeOption(
                "Sky Vaults", "The pack's skyblock world", WorldType.SKY_VAULTS);
        final ToggleButton normalWorldButton = createWorldTypeOption(
                "Normal world", "Standard overworld", WorldType.NORMAL);
        (currentSettings.worldType() == WorldType.SKY_VAULTS ? skyVaultsButton : normalWorldButton)
                .setSelected(true);
        worldTypeGroup.selectedToggleProperty().addListener((observable, previousToggle, newToggle) -> {
            if (newToggle == null && previousToggle != null) {
                previousToggle.setSelected(true);
            }
        });
        final HBox worldTypeRow = new HBox(10, skyVaultsButton, normalWorldButton);

        final Label worldTypeNote = new Label("only used when the world is first created");
        worldTypeNote.getStyleClass().add("field-note");
        final HBox worldTypeLabelRow = new HBox(8, createFieldLabel("World type"), worldTypeNote);
        worldTypeLabelRow.setAlignment(Pos.BASELINE_LEFT);
        return createSectionCard("2 \u00b7 SERVER",
                createFieldLabel("Name in the server list"),
                motdField,
                worldTypeLabelRow,
                worldTypeRow);
    }

    private ToggleButton createWorldTypeOption(
            final String optionTitle, final String optionDetail, final WorldType worldType) {
        final Label titleLabel = new Label(optionTitle);
        titleLabel.getStyleClass().add("option-title");
        final Label detailLabel = new Label(optionDetail);
        detailLabel.getStyleClass().add("option-detail");
        // No wrapping: a wrapped label inside a button is measured at almost no width,
        // which made each option card hundreds of pixels tall.
        final VBox optionContent = new VBox(3, titleLabel, detailLabel);

        final ToggleButton optionButton = new ToggleButton();
        optionButton.setGraphic(optionContent);
        optionButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        optionButton.setUserData(worldType);
        optionButton.setToggleGroup(worldTypeGroup);
        optionButton.getStyleClass().add("option-card");
        optionButton.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(optionButton, Priority.ALWAYS);
        return optionButton;
    }

    private VBox createPlayersSection(final ServerSettings currentSettings) {
        whitelistField.setText(String.join("\n", currentSettings.whitelistedPlayers()));
        whitelistField.setPromptText("One Minecraft name per line");
        whitelistField.setPrefRowCount(3);
        operatorsField.setText(String.join("\n", currentSettings.operators()));
        operatorsField.setPromptText("One Minecraft name per line");
        operatorsField.setPrefRowCount(3);

        final VBox whitelistColumn = new VBox(6,
                createFieldLabel("Whitelist"), whitelistField,
                createFieldNote("Only these players can join. The server is kept to this list."));
        final VBox operatorsColumn = new VBox(6,
                createFieldLabel("Operators"), operatorsField,
                createFieldNote("Can run commands in game. Kept to this list too."));
        HBox.setHgrow(whitelistColumn, Priority.ALWAYS);
        HBox.setHgrow(operatorsColumn, Priority.ALWAYS);
        whitelistColumn.setMaxWidth(Double.MAX_VALUE);
        operatorsColumn.setMaxWidth(Double.MAX_VALUE);
        whitelistColumn.setPrefWidth(0);
        operatorsColumn.setPrefWidth(0);
        final HBox playersRow = new HBox(12, whitelistColumn, operatorsColumn);

        return createSectionCard("3 \u00b7 WHO CAN JOIN", playersRow);
    }

    private VBox createInternetSection(final ServerSettings currentSettings, final boolean isPlayitKeyStored) {
        final Label sectionNote = createFieldNote("Friends outside your network join through free playit.gg"
                + " tunnels. Leave this empty to play on your own network only.");

        playitKeyField.setPromptText(isPlayitKeyStored ? "Stored. Leave empty to keep it" : "Paste the agent's secret key");
        final Hyperlink playitLink = new Hyperlink("Get a key on playit.gg \u2197");
        playitLink.getStyleClass().add("web-link");
        playitLink.setOnAction(ignoredEvent -> {
            webPageOpener.accept(SetupService.PLAYIT_AGENTS_URL);
            playitLink.setVisited(false);
        });
        final HBox keyLabelRow = new HBox(8, createFieldLabel("playit.gg secret key"), playitLink);
        keyLabelRow.setAlignment(Pos.BASELINE_LEFT);
        removePlayitKeyCheckBox.setVisible(isPlayitKeyStored);
        removePlayitKeyCheckBox.managedProperty().bind(removePlayitKeyCheckBox.visibleProperty());
        removePlayitKeyCheckBox.selectedProperty().addListener((observable, wasSelected, isSelected) ->
                playitKeyField.setDisable(isSelected));

        gameTunnelField.setText(currentSettings.tunnelAddresses().gameAddress().orElse(""));
        gameTunnelField.setPromptText("e.g. name.tun.ply.gg");
        voiceTunnelField.setText(currentSettings.tunnelAddresses().voiceAddress().orElse(""));
        voiceTunnelField.setPromptText("e.g. name.tun.ply.gg:49253");
        final VBox gameColumn = new VBox(6,
                createFieldLabel("Address friends type"), gameTunnelField,
                createFieldNote("Your Minecraft Java tunnel. Shared from the server screen."));
        final VBox voiceColumn = new VBox(6,
                createFieldLabel("Voice chat tunnel"), voiceTunnelField,
                createFieldNote("Your voice chat (UDP) tunnel, with its port."));
        HBox.setHgrow(gameColumn, Priority.ALWAYS);
        HBox.setHgrow(voiceColumn, Priority.ALWAYS);
        gameColumn.setMaxWidth(Double.MAX_VALUE);
        voiceColumn.setMaxWidth(Double.MAX_VALUE);
        gameColumn.setPrefWidth(0);
        voiceColumn.setPrefWidth(0);
        final HBox addressRow = new HBox(12, gameColumn, voiceColumn);

        return createSectionCard("4 \u00b7 PLAY OVER THE INTERNET (OPTIONAL)",
                sectionNote,
                keyLabelRow,
                playitKeyField,
                removePlayitKeyCheckBox,
                addressRow);
    }

    private TitledPane createAdvancedSection(final ServerSettings currentSettings) {
        currentSettings.instanceDirectory()
                .ifPresent(instanceDirectory -> instanceDirectoryField.setText(instanceDirectory.toString()));
        instanceDirectoryField.setPromptText("Empty on a machine without one, e.g. a friend's");
        instanceDirectoryField.setOnAction(ignoredEvent -> checkInstanceFolder());
        instanceDirectoryField.focusedProperty().addListener((observable, wasFocused, isFocused) -> {
            if (!isFocused) {
                checkInstanceFolder();
            }
        });
        HBox.setHgrow(instanceDirectoryField, Priority.ALWAYS);

        final Button browseButton = new Button("Browse\u2026");
        browseButton.setOnAction(ignoredEvent -> chooseInstanceFolder(browseButton));
        final HBox folderRow = new HBox(8, instanceDirectoryField, browseButton);

        instanceCheckLabel.setWrapText(true);
        instanceCheckLabel.setMaxWidth(Double.MAX_VALUE);
        instanceCheckLabel.managedProperty().bind(instanceCheckLabel.visibleProperty());
        instanceCheckLabel.setVisible(false);

        final VBox advancedContent = new VBox(8,
                createFieldNote("Only for the owner's machine. Choose the pack's folder in CurseForge"
                        + " (it holds minecraftinstance.json). The server then follows your pack version"
                        + " and picks up mods you added that both sides need. Leave it empty on a"
                        + " friend's machine."),
                folderRow,
                instanceCheckLabel);

        final TitledPane advancedPane = new TitledPane(
                "Advanced: use my CurseForge instance (optional)", advancedContent);
        advancedPane.getStyleClass().add("advanced-pane");
        advancedPane.setAnimated(false);
        advancedPane.setExpanded(currentSettings.instanceDirectory().isPresent());
        return advancedPane;
    }

    private void chooseInstanceFolder(final Button browseButton) {
        final DirectoryChooser folderChooser = new DirectoryChooser();
        folderChooser.setTitle("Choose the pack's CurseForge instance folder");
        findExistingFolder(instanceDirectoryField.getText().trim())
                .ifPresent(existingFolder -> folderChooser.setInitialDirectory(existingFolder.toFile()));
        final File chosenFolder = folderChooser.showDialog(browseButton.getScene().getWindow());
        if (chosenFolder != null) {
            instanceDirectoryField.setText(chosenFolder.getAbsolutePath());
            checkInstanceFolder();
        }
    }

    private static Optional<Path> findExistingFolder(final String folderText) {
        if (folderText.isEmpty()) {
            return Optional.empty();
        }
        try {
            Path candidateFolder = Path.of(folderText);
            while (candidateFolder != null && !Files.isDirectory(candidateFolder)) {
                candidateFolder = candidateFolder.getParent();
            }
            return Optional.ofNullable(candidateFolder);
        } catch (final RuntimeException invalidPath) {
            return Optional.empty();
        }
    }

    private void checkInstanceFolder() {
        final String folderText = instanceDirectoryField.getText().trim();
        if (folderText.equals(lastCheckedInstanceText)) {
            return;
        }
        lastCheckedInstanceText = folderText;
        if (folderText.isEmpty()) {
            instanceCheckLabel.setVisible(false);
            return;
        }
        showInstanceCheck("Checking the folder\u2026", CHECK_PENDING_STYLE);
        backgroundTaskRunner.runInBackground(
                () -> setupService.checkInstanceFolder(Path.of(folderText)),
                checkResult -> {
                    if (!folderText.equals(instanceDirectoryField.getText().trim())) {
                        return;
                    }
                    if (checkResult.isSuccess()) {
                        showInstanceCheck("\u2713 " + checkResult.getValue(), CHECK_FOUND_STYLE);
                        return;
                    }
                    final UserFacingError checkError = checkResult.getError();
                    showInstanceCheck("\u26a0 " + checkError.getErrorMessage()
                            + (checkError.getSuggestedAction().isBlank()
                                    ? "" : " " + checkError.getSuggestedAction()),
                            CHECK_PROBLEM_STYLE);
                });
    }

    private void showInstanceCheck(final String checkText, final String checkStyle) {
        instanceCheckLabel.getStyleClass().removeAll(
                CHECK_PENDING_STYLE, CHECK_FOUND_STYLE, CHECK_PROBLEM_STYLE);
        instanceCheckLabel.getStyleClass().add(checkStyle);
        instanceCheckLabel.setText(checkText);
        instanceCheckLabel.setVisible(true);
    }

    private static VBox createSectionCard(final String headingText, final Node... sectionContent) {
        final Label headingLabel = new Label(headingText);
        headingLabel.getStyleClass().add("section-heading");
        final VBox sectionCard = new VBox(headingLabel);
        sectionCard.getChildren().addAll(sectionContent);
        sectionCard.getStyleClass().add("section-card");
        return sectionCard;
    }

    private static Label createFieldLabel(final String labelText) {
        final Label fieldLabel = new Label(labelText);
        fieldLabel.getStyleClass().add("field-label");
        return fieldLabel;
    }

    private static Label createFieldNote(final String noteText) {
        final Label fieldNote = new Label(noteText);
        fieldNote.getStyleClass().add("field-note");
        fieldNote.setWrapText(true);
        return fieldNote;
    }

    private void saveSetup(final ServerSettings currentSettings) {
        final WorldType chosenWorldType = worldTypeGroup.getSelectedToggle() == null
                ? WorldType.SKY_VAULTS
                : (WorldType) worldTypeGroup.getSelectedToggle().getUserData();
        final String instanceDirectoryText = instanceDirectoryField.getText().trim();
        final String motdText = motdField.getText().trim();
        final List<String> whitelistedPlayers = splitLines(whitelistField.getText());
        final List<String> operators = splitLines(operatorsField.getText());
        final String apiKey = apiKeyField.getText().trim();
        final String playitKey = playitKeyField.getText().trim();
        final boolean removePlayitKey = removePlayitKeyCheckBox.isSelected();
        final TunnelAddresses tunnelAddresses = new TunnelAddresses(
                Optional.of(gameTunnelField.getText()), Optional.of(voiceTunnelField.getText()));
        askAboutUnknownMods(instanceDirectoryText, () -> backgroundTaskRunner.runInBackground(
                () -> setupService.saveSetup(new ServerSettings(
                        parseInstanceDirectory(instanceDirectoryText),
                        currentSettings.memoryGigabytes(),
                        chosenWorldType,
                        currentSettings.gamePort(),
                        currentSettings.voicePort(),
                        motdText.isEmpty() ? ServerSettings.DEFAULT_MOTD : motdText,
                        whitelistedPlayers,
                        operators,
                        currentSettings.difficulty(),
                        currentSettings.viewDistance(),
                        tunnelAddresses), apiKey, playitKey, removePlayitKey),
                saveResult -> {
                    if (saveResult.isFailure()) {
                        errorReporter.reportError(saveResult.getError());
                        return;
                    }
                    onSaved.accept(saveResult.getValue());
                }));
    }

    /**
     * Asks about added mods ServerCraft doesn't know, remembers the answers, then goes on.
     * Cancelling stops there, with nothing saved.
     */
    private void askAboutUnknownMods(final String instanceDirectoryText, final Runnable continueSaving) {
        backgroundTaskRunner.runInBackground(
                () -> setupService.findUnknownMods(parseInstanceDirectory(instanceDirectoryText)),
                unknownModsResult -> {
                    if (unknownModsResult.isFailure()) {
                        errorReporter.reportError(unknownModsResult.getError());
                        return;
                    }
                    if (unknownModsResult.getValue().isEmpty()) {
                        continueSaving.run();
                        return;
                    }
                    new ModSidesDialog(
                            unknownModsResult.getValue(),
                            setupService.getOwnerModSidesFile(),
                            instanceDirectoryField.getScene().getWindow())
                            .showAndWait()
                            .ifPresent(chosenSides -> saveModSides(chosenSides, continueSaving));
                });
    }

    private void saveModSides(final Map<Integer, ModSide> chosenSides, final Runnable continueSaving) {
        backgroundTaskRunner.runInBackground(
                () -> setupService.saveModSides(chosenSides),
                saveResult -> {
                    if (saveResult.isFailure()) {
                        errorReporter.reportError(saveResult.getError());
                        return;
                    }
                    continueSaving.run();
                });
    }

    private static Optional<Path> parseInstanceDirectory(final String instanceDirectoryText) {
        return instanceDirectoryText.isEmpty() ? Optional.empty() : Optional.of(Path.of(instanceDirectoryText));
    }

    private static List<String> splitLines(final String fieldText) {
        return fieldText.lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .toList();
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }
}
