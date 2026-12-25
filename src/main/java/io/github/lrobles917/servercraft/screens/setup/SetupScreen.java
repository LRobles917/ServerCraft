package io.github.lrobles917.servercraft.screens.setup;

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
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.TunnelAddresses;
import io.github.lrobles917.servercraft.settings.WorldType;
import io.github.lrobles917.servercraft.ui.ModSidesDialog;
import io.github.lrobles917.servercraft.ui.ThemeSwitcher;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * The setup screen, shown on first run and from the server screen's Settings button.
 * Five sections: the user's own CurseForge API key; the pack ({@link PackControl}), the
 * built-in one or a CurseForge instance, with a line saying what it holds; the server's
 * name in the server list and its world type ({@link WorldTypeControl}); who can join
 * (whitelist and operators); and, optionally, play over the internet through playit.gg
 * tunnels (#8): the agent's secret key and the game and voice chat addresses. Saving asks
 * about added mods ServerCraft doesn't know ({@link ModSidesDialog}), then runs
 * {@link SetupService}, which writes the server's settings, the {@code .env} once, and the
 * generated compose.yaml.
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
    private final SetupService setupService;

    private final PasswordField apiKeyField = new PasswordField();
    private final TextField motdField = new TextField();
    private final TextArea whitelistField = new TextArea();
    private final TextArea operatorsField = new TextArea();
    private final PasswordField playitKeyField = new PasswordField();
    private final CheckBox removePlayitKeyCheckBox = new CheckBox("Turn the tunnel off and forget the key");
    private final TextField gameTunnelField = new TextField();
    private final TextField voiceTunnelField = new TextField();
    private final Label packCheckLabel = new Label();
    private final VBox worldTypeBox = new VBox();
    private final Button saveButton = new Button("Save and continue");
    private PackControl packControl;
    private WorldTypeControl worldTypeControl;
    /** The pack the form is filled in for, so its world types and default name follow the choice. */
    private PackDefinition shownPack;

    /**
     * @param appPaths             the per-OS paths the setup saves into
     * @param backgroundTaskRunner runs the save and the folder check off the UI thread
     * @param errorReporter        where a failed save is reported
     * @param themeSwitcher        makes the moon/sun theme button in the header
     * @param onSaved              receives the one-line confirmation, then the window
     *                             switches to the server screen
     * @param webPageOpener        opens a web address in the user's default browser
     */
    public SetupScreen(
            final AppPathsService appPaths,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter,
            final ThemeSwitcher themeSwitcher,
            final Consumer<String> onSaved,
            final Consumer<String> webPageOpener) {
        super("Setup");
        this.appPaths = appPaths;
        this.backgroundTaskRunner = backgroundTaskRunner;
        this.errorReporter = errorReporter;
        this.onSaved = onSaved;
        this.webPageOpener = webPageOpener;
        this.themeSwitcher = themeSwitcher;
        this.setupService = new SetupService(appPaths, isLinux());
    }

    @Override
    protected Parent createRootNode() {
        final OperationResult<ServerProfile> serverResult = setupService.loadServer();
        if (serverResult.isFailure()) {
            // The form shows the defaults, and saving fails with the same error, so the file stays.
            errorReporter.reportError(serverResult.getError());
        }
        final ServerProfile server = serverResult.isSuccess()
                ? serverResult.getValue()
                : new ServerProfile("", "", "", ServerSettings.defaultSettings(), Optional.empty());
        final ServerSettings currentSettings = server.settings();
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
                createPackSection(server),
                createServerSection(server),
                createPlayersSection(currentSettings),
                createInternetSection(currentSettings, setupService.isPlayitKeyStored()));
        columnBox.getStyleClass().add("setup-column");
        columnBox.setMaxWidth(640);

        final StackPane centeringPane = new StackPane(columnBox);
        centeringPane.setAlignment(Pos.TOP_CENTER);
        centeringPane.getStyleClass().add("screen-root");

        final ScrollPane scrollPane = new ScrollPane(centeringPane);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("setup-scroll");

        checkPack(server);
        listPacks();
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

    private VBox createPackSection(final ServerProfile server) {
        packControl = new PackControl(setupService.getCurrentPackChoice(server), () -> checkPack(server));
        packCheckLabel.setWrapText(true);
        packCheckLabel.setMaxWidth(Double.MAX_VALUE);
        return createSectionCard("2 \u00b7 PACK",
                createFieldLabel("What the server runs"),
                packControl.getRootNode(),
                packCheckLabel,
                createFieldNote("The list has the packs you installed with CurseForge on this PC. The server"
                        + " also gets the mods you added to one, if players need them too."));
    }

    private VBox createServerSection(final ServerProfile server) {
        motdField.setText(server.settings().motd());
        motdField.setPromptText("The server's name in the server list");
        shownPack = server.getPackDefinition();
        showWorldTypes(server);

        final Label worldTypeNote = new Label("only used when the world is first created");
        worldTypeNote.getStyleClass().add("field-note");
        final HBox worldTypeLabelRow = new HBox(8, createFieldLabel("World type"), worldTypeNote);
        worldTypeLabelRow.setAlignment(Pos.BASELINE_LEFT);
        return createSectionCard("3 \u00b7 SERVER",
                createFieldLabel("Name in the server list"),
                motdField,
                worldTypeLabelRow,
                worldTypeBox);
    }

    /** Lists the shown pack's world types, on the server's own when it is still the server's pack. */
    private void showWorldTypes(final ServerProfile server) {
        final List<WorldType> offeredTypes = shownPack.getOfferedWorldTypes();
        final boolean isServersPack = shownPack.packProjectId() == server.getPackDefinition().packProjectId();
        worldTypeControl = new WorldTypeControl(
                offeredTypes, isServersPack ? server.settings().worldType() : offeredTypes.getFirst());
        worldTypeBox.getChildren().setAll(worldTypeControl.getRootNode());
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

        return createSectionCard("4 \u00b7 WHO CAN JOIN", playersRow);
    }

    private VBox createInternetSection(final ServerSettings currentSettings, final boolean isPlayitKeyStored) {
        final Label sectionNote = createFieldNote("Friends outside your network join through free playit.gg"
                + " tunnels. Leave this empty to play on your own network only.");

        playitKeyField.setPromptText(
                isPlayitKeyStored ? "Stored. Leave empty to keep it" : "Paste the agent's secret key");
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

        return createSectionCard("5 \u00b7 PLAY OVER THE INTERNET (OPTIONAL)",
                sectionNote,
                keyLabelRow,
                playitKeyField,
                removePlayitKeyCheckBox,
                addressRow);
    }

    private void listPacks() {
        backgroundTaskRunner.runInBackground(
                () -> OperationResult.success(setupService.listPackChoices()),
                choicesResult -> {
                    if (choicesResult.isSuccess()) {
                        packControl.showChoices(choicesResult.getValue());
                    }
                });
    }

    /**
     * Says what the chosen pack is, and fills in the parts of the form that depend on it.
     * Saving waits for that, so a world type of one pack is never saved with another.
     */
    private void checkPack(final ServerProfile server) {
        final Optional<Path> chosenDirectory = packControl.getChosenInstanceDirectory();
        showPackCheck("Checking the pack\u2026", CHECK_PENDING_STYLE);
        saveButton.setDisable(true);
        backgroundTaskRunner.runInBackground(
                () -> setupService.checkPack(chosenDirectory),
                checkResult -> {
                    if (!chosenDirectory.equals(packControl.getChosenInstanceDirectory())) {
                        return;
                    }
                    saveButton.setDisable(false);
                    if (checkResult.isSuccess()) {
                        showPackCheck("\u2713 " + checkResult.getValue().summary(), CHECK_FOUND_STYLE);
                        showPack(server, checkResult.getValue().definition());
                        return;
                    }
                    final UserFacingError checkError = checkResult.getError();
                    showPackCheck("\u26a0 " + checkError.getErrorMessage()
                            + (checkError.getSuggestedAction().isBlank()
                                    ? "" : " " + checkError.getSuggestedAction()),
                            CHECK_PROBLEM_STYLE);
                });
    }

    private void showPack(final ServerProfile server, final PackDefinition chosenPack) {
        final PackDefinition previousPack = shownPack;
        shownPack = chosenPack;
        if (previousPack.packProjectId() == chosenPack.packProjectId()) {
            return;
        }
        // A name the owner typed stays; the one made from the pack's name follows the pack.
        if (motdField.getText().trim().equals(ServerSettings.createDefaultMotd(previousPack.packName()))) {
            motdField.setText(ServerSettings.createDefaultMotd(chosenPack.packName()));
        }
        showWorldTypes(server);
    }

    private void showPackCheck(final String checkText, final String checkStyle) {
        packCheckLabel.getStyleClass().removeAll(
                CHECK_PENDING_STYLE, CHECK_FOUND_STYLE, CHECK_PROBLEM_STYLE);
        packCheckLabel.getStyleClass().add(checkStyle);
        packCheckLabel.setText(checkText);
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
        final OperationResult<WorldType> worldTypeResult = worldTypeControl.getChosenWorldType();
        if (worldTypeResult.isFailure()) {
            errorReporter.reportError(worldTypeResult.getError());
            return;
        }
        final Optional<Path> instanceDirectory = packControl.getChosenInstanceDirectory();
        final String motdText = motdField.getText().trim();
        final List<String> whitelistedPlayers = splitLines(whitelistField.getText());
        final List<String> operators = splitLines(operatorsField.getText());
        final String apiKey = apiKeyField.getText().trim();
        final String playitKey = playitKeyField.getText().trim();
        final boolean removePlayitKey = removePlayitKeyCheckBox.isSelected();
        final TunnelAddresses tunnelAddresses = new TunnelAddresses(
                Optional.of(gameTunnelField.getText()), Optional.of(voiceTunnelField.getText()));
        askAboutUnknownMods(instanceDirectory, () -> backgroundTaskRunner.runInBackground(
                () -> setupService.saveSetup(new ServerSettings(
                        instanceDirectory,
                        currentSettings.memoryGigabytes(),
                        worldTypeResult.getValue(),
                        currentSettings.gamePort(),
                        currentSettings.voicePort(),
                        motdText,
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
    private void askAboutUnknownMods(final Optional<Path> instanceDirectory, final Runnable continueSaving) {
        backgroundTaskRunner.runInBackground(
                () -> setupService.findUnknownMods(instanceDirectory),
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
                            motdField.getScene().getWindow())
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
