package io.github.lrobles917.servercraft.screens.server;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Supplier;

import io.github.lrobles917.servercraft.boot.BootPlatform;
import io.github.lrobles917.servercraft.boot.BootStartService;
import io.github.lrobles917.servercraft.boot.BootStartState;
import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.compose.PlayitKeyFileService;
import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Screen;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.download.CurseForgeFileService;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileEntry;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.runtime.ContainerRuntimeService;
import io.github.lrobles917.servercraft.runtime.ProcessCommandRunner;
import io.github.lrobles917.servercraft.runtime.RuntimeDetection;
import io.github.lrobles917.servercraft.server.ContainerCommandService;
import io.github.lrobles917.servercraft.server.HostNameResolver;
import io.github.lrobles917.servercraft.server.JoinTextService;
import io.github.lrobles917.servercraft.server.PlayerListSyncService;
import io.github.lrobles917.servercraft.server.PreflightIssue;
import io.github.lrobles917.servercraft.server.PreflightReport;
import io.github.lrobles917.servercraft.server.PreflightService;
import io.github.lrobles917.servercraft.server.ProfileSwitchService;
import io.github.lrobles917.servercraft.server.ServerFilesUnpackOutcome;
import io.github.lrobles917.servercraft.server.ServerFilesUnpackService;
import io.github.lrobles917.servercraft.server.ServerLogTailer;
import io.github.lrobles917.servercraft.server.ServerRuntimeState;
import io.github.lrobles917.servercraft.server.ServerStatusDetail;
import io.github.lrobles917.servercraft.server.ServerStatusService;
import io.github.lrobles917.servercraft.server.ServerSwapService;
import io.github.lrobles917.servercraft.server.StartFailure;
import io.github.lrobles917.servercraft.server.StartFailureService;
import io.github.lrobles917.servercraft.server.StartPreparationService;
import io.github.lrobles917.servercraft.server.SwapQuestion;
import io.github.lrobles917.servercraft.server.VoiceChatAddressService;
import io.github.lrobles917.servercraft.server.WorldFolderService;
import io.github.lrobles917.servercraft.serverfiles.ServerRebuildService;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.ui.ServerRebuildFlow;
import io.github.lrobles917.servercraft.ui.ThemeSwitcher;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * The server screen: status, players and memory, the address friends join at with a
 * Copy button and the playit.gg tunnel's state (#8), the RAM control (#10, see
 * {@link MemoryControl}), Start, Stop and Restart, the "Start when this PC boots"
 * switch (#8, see {@link BootStartService}), a live log pane that follows the
 * container log, and a console line that talks over RCON. The header names the active
 * server, with a menu that swaps it for another one (#42). Every container call runs off
 * the UI thread; a failure becomes a dialog plus a log entry, and a preflight warning
 * asks for a confirmation instead of stopping Start (#10).
 */
public final class ServerScreen extends Screen {

    private static final int MAXIMUM_LOG_LINES = 2000;
    private static final Duration STATUS_REFRESH_PERIOD = Duration.seconds(10);
    private static final String ENGINE_NOT_RUNNING_STATUS = "container engine not running";
    private static final String STATUS_RUNNING_STYLE = "status-running";
    private static final String STATUS_STARTING_STYLE = "status-starting";
    private static final String STATUS_STOPPED_STYLE = "status-stopped";
    private static final String STATUS_PROBLEM_STYLE = "status-problem";
    private static final String CHECK_FOUND_STYLE = "check-found";
    private static final String CHECK_PROBLEM_STYLE = "check-problem";
    private static final String FIELD_NOTE_STYLE = "field-note";
    private static final String COPY_JOIN_TEXT = "Copy for friends";
    private static final String COPY_ADDRESS_TEXT = "Copy";
    private static final String GETTING_READY_TEXT = "getting ready";

    private final AppPathsService appPaths;
    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;
    private final ServerNavigation navigation;
    private final ThemeSwitcher themeSwitcher;

    private final CommandRunner commandRunner = new ProcessCommandRunner();
    private final ContainerRuntimeService runtimeService =
            new ContainerRuntimeService(commandRunner);
    private final MemoryAllocationService memoryService =
            MemoryAllocationService.createForThisComputer(commandRunner);
    private final EnvFileService envFileService = new EnvFileService();
    private final PlayitKeyFileService playitKeyFileService = new PlayitKeyFileService();
    private final ProfileStoreService profileStore;
    private final MemoryControl memoryControl;
    private final InstanceChangeControl instanceChangeControl;
    private final ProfilePackService profilePackService;
    private final ServerRebuildService rebuildService;
    private final StartFailureService startFailureService = new StartFailureService();
    private final BootStartService bootStartService;
    private final CheckBox bootStartCheckBox;

    private final Label statusLabel = new Label("checking\u2026");
    private final Label playersLabel = new Label("-");
    private final Label memoryLabel = new Label("-");
    private final Button startButton = new Button("Start");
    private final Button stopButton = new Button("Stop");
    private final Button restartButton = new Button("Restart");
    private final TextArea logArea = new TextArea();
    private final TextField consoleField = new TextField();
    private final Button sendConsoleButton = new Button("Send");
    private final Button settingsButton = new Button("Settings\u2026");
    private final Label titleLabel = new Label("ServerCraft");
    private final MenuButton switchMenu = new MenuButton("Switch server");
    private final Label switchBackLabel = new Label();
    private final Button switchBackButton = new Button();
    private final HBox switchBackRow = new HBox(switchBackLabel, switchBackButton);
    private final Button copyJoinTextButton = new Button(COPY_JOIN_TEXT);
    private final Label shareAddressLabel = new Label("-");
    private final Button copyAddressButton = new Button(COPY_ADDRESS_TEXT);
    private final Label tunnelStateLabel = new Label();

    private Timeline statusRefreshTimeline;
    private ServerLogTailer logTailer;
    private int logLineCount;
    private List<String> composeCommand = List.of();
    private ServerRuntimeState lastSeenState = ServerRuntimeState.STOPPED;
    private boolean whitelistAppliedForThisRun;
    private boolean isTunnelConfigured;
    /** What Start or a switch is doing; blank when neither is. */
    private String busyText = "";
    /** The log since Start, until the server runs, to find the mod behind a failed start (#43). */
    private Optional<List<String>> startLog = Optional.empty();
    /** The server a switch stopped, until the new one runs. */
    private Optional<ServerProfile> stoppedServer = Optional.empty();

    /**
     * Where the header's buttons lead.
     *
     * @param openSettings shows the active server's settings
     * @param openServers  shows every saved server
     * @param addServer    shows the form for a new server
     */
    public record ServerNavigation(Runnable openSettings, Runnable openServers, Runnable addServer) {

        public ServerNavigation {
            Objects.requireNonNull(openSettings, "openSettings");
            Objects.requireNonNull(openServers, "openServers");
            Objects.requireNonNull(addServer, "addServer");
        }
    }

    /**
     * @param appPaths            the per-OS paths the generated server lives in
     * @param backgroundTaskRunner runs every container call off the UI thread
     * @param errorReporter       where failures are reported
     * @param themeSwitcher       makes the moon/sun theme button in the header
     * @param navigation          where the header's buttons lead
     */
    public ServerScreen(
            final AppPathsService appPaths,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter,
            final ThemeSwitcher themeSwitcher,
            final ServerNavigation navigation) {
        super("ServerCraft");
        this.appPaths = appPaths;
        this.backgroundTaskRunner = backgroundTaskRunner;
        this.errorReporter = errorReporter;
        this.navigation = navigation;
        this.themeSwitcher = themeSwitcher;
        this.profileStore = new ProfileStoreService(appPaths);
        this.memoryControl = new MemoryControl(
                new ServerMemoryService(profileStore, memoryService, System.getenv()),
                backgroundTaskRunner,
                errorReporter);
        this.profilePackService = new ProfilePackService(
                profileStore, PackResolutionService.createForConfigDirectory(appPaths.getConfigDirectory()));
        this.instanceChangeControl = new InstanceChangeControl(
                new InstanceChangeService(profileStore, appPaths.getConfigDirectory()),
                backgroundTaskRunner,
                errorReporter,
                this::appendToLog,
                this::rebuildServer);
        this.rebuildService = ServerRebuildService.createFor(
                appPaths,
                WorldFolderService.createFor(commandRunner, runtimeService),
                () -> runtimeService.detectRuntime().flatMap(detection -> new ContainerCommandService(
                        commandRunner, detection.composeCommand(), appPaths.getDataDirectory().resolve("compose.yaml"))
                        .isContainerRunning()));
        this.bootStartService = BootStartService.forCurrentSystem(appPaths.getLogDirectory(), commandRunner);
        this.bootStartCheckBox = new CheckBox(bootStartService.getPlatform().getSwitchLabel());
    }

    @Override
    protected Parent createRootNode() {
        logArea.setEditable(false);
        logArea.setWrapText(true);
        logArea.getStyleClass().add("server-log");
        consoleField.setPromptText("Console command, e.g. list or say hello");
        settingsButton.setOnAction(ignoredEvent -> navigation.openSettings().run());
        startButton.setOnAction(ignoredEvent -> startServer());
        stopButton.setOnAction(ignoredEvent -> {
            startLog = Optional.empty();
            runCommand(() -> containerCommands().stopServer(), ignoredStop -> refreshStatus());
        });
        restartButton.setOnAction(ignoredEvent ->
                runCommand(() -> containerCommands().restartServer(), ignoredRestart -> refreshStatus()));
        sendConsoleButton.setOnAction(ignoredEvent -> sendConsoleCommand());
        consoleField.setOnAction(ignoredEvent -> sendConsoleCommand());
        startButton.getStyleClass().add("primary-button");
        statusLabel.getStyleClass().add("status-pill");
        setStatusTone(STATUS_STOPPED_STYLE);

        titleLabel.getStyleClass().add("screen-title");
        statusLabel.setMinWidth(Region.USE_PREF_SIZE);
        switchMenu.setMinWidth(Region.USE_PREF_SIZE);
        settingsButton.setMinWidth(Region.USE_PREF_SIZE);
        final Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        final HBox headerRow = new HBox(12, titleLabel, statusLabel, headerSpacer,
                themeSwitcher.createToggleButton(), switchMenu, settingsButton);
        headerRow.getStyleClass().add("server-row");

        final Label playersHeading = new Label("Online:");
        playersHeading.getStyleClass().add("server-label");
        final Label memoryHeading = new Label("Container memory:");
        memoryHeading.getStyleClass().add("server-label");
        final HBox statusRow = new HBox(8, playersHeading, playersLabel,
                createRowGap(), memoryHeading, memoryLabel);
        statusRow.getStyleClass().add("server-row");
        bootStartCheckBox.setOnAction(ignoredEvent -> changeBootStart());
        bootStartCheckBox.setDisable(true);
        final Region controlSpacer = new Region();
        HBox.setHgrow(controlSpacer, Priority.ALWAYS);
        final HBox controlRow = new HBox(10, startButton, stopButton, restartButton, controlSpacer,
                bootStartCheckBox);
        controlRow.getStyleClass().add("server-row");
        final Label shareHeading = new Label("Friends join at:");
        shareHeading.getStyleClass().add("server-label");
        shareAddressLabel.getStyleClass().add("share-address");
        copyAddressButton.setOnAction(ignoredEvent -> copyShareAddress());
        copyAddressButton.managedProperty().bind(copyAddressButton.visibleProperty());
        copyAddressButton.setVisible(false);
        tunnelStateLabel.managedProperty().bind(tunnelStateLabel.visibleProperty());
        tunnelStateLabel.setVisible(false);
        copyJoinTextButton.setTooltip(new Tooltip(
                "Copies the pack, its version, the mods to add and the address, to send to your friends"));
        copyJoinTextButton.setOnAction(ignoredEvent -> copyJoinText());
        copyJoinTextButton.setMinWidth(Region.USE_PREF_SIZE);
        final Region shareSpacer = new Region();
        HBox.setHgrow(shareSpacer, Priority.ALWAYS);
        final HBox shareRow = new HBox(8, shareHeading, shareAddressLabel, copyAddressButton, tunnelStateLabel,
                shareSpacer, copyJoinTextButton);
        shareRow.getStyleClass().add("server-row");
        final VBox serverCard = createCard(
                "SERVER", createSwitchBackRow(), controlRow, statusRow, shareRow, instanceChangeControl.getRootNode());

        final VBox memoryCard = createCard("SERVER RAM", memoryControl.getRootNode());

        HBox.setHgrow(consoleField, Priority.ALWAYS);
        final HBox consoleRow = new HBox(8, consoleField, sendConsoleButton);
        consoleRow.getStyleClass().add("server-row");
        VBox.setVgrow(logArea, Priority.ALWAYS);
        final VBox logCard = createCard("LOG AND CONSOLE", logArea, consoleRow);
        VBox.setVgrow(logCard, Priority.ALWAYS);

        final VBox rootBox = new VBox(headerRow, serverCard, memoryCard, logCard);
        rootBox.getStyleClass().addAll("screen-root", "server-root");
        return rootBox;
    }

    private HBox createSwitchBackRow() {
        switchBackLabel.getStyleClass().add("instance-change");
        switchBackLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(switchBackLabel, Priority.ALWAYS);
        switchBackButton.setMinWidth(Region.USE_PREF_SIZE);
        switchBackRow.getStyleClass().add("server-row");
        switchBackRow.managedProperty().bind(switchBackRow.visibleProperty());
        switchBackRow.setVisible(false);
        return switchBackRow;
    }

    private static VBox createCard(final String headingText, final Node... cardContent) {
        final Label headingLabel = new Label(headingText);
        headingLabel.getStyleClass().add("section-heading");
        final VBox card = new VBox(8, headingLabel);
        card.getChildren().addAll(cardContent);
        card.getStyleClass().add("section-card");
        return card;
    }

    private static Region createRowGap() {
        final Region rowGap = new Region();
        rowGap.setMinWidth(16);
        return rowGap;
    }

    private void setStatusTone(final String toneStyle) {
        statusLabel.getStyleClass().removeAll(
                STATUS_RUNNING_STYLE, STATUS_STARTING_STYLE, STATUS_STOPPED_STYLE, STATUS_PROBLEM_STYLE);
        statusLabel.getStyleClass().add(toneStyle);
    }

    @Override
    public void onScreenShown() {
        // Coming back (e.g. from Settings) re-syncs the whitelist if the server is running.
        whitelistAppliedForThisRun = false;
        lastSeenState = ServerRuntimeState.STOPPED;
        refreshActiveServer();
        refreshBootStartState();
        refreshRuntime();
    }

    /** Shows everything that depends on which server is the active one. */
    private void refreshActiveServer() {
        refreshShareAddress();
        instanceChangeControl.refresh();
        backgroundTaskRunner.runInBackground(profileStore::listProfiles, listResult -> {
            if (listResult.isFailure()) {
                errorReporter.reportError(listResult.getError());
                return;
            }
            showServerNames(listResult.getValue());
        });
    }

    private void showServerNames(final List<ProfileEntry> entries) {
        switchMenu.getItems().clear();
        for (final ProfileEntry entry : entries) {
            final String serverName = entry.profileResult().isSuccess()
                    ? entry.profileResult().getValue().name() : entry.id();
            if (entry.isActive()) {
                titleLabel.setText(serverName);
            } else if (entry.profileResult().isSuccess()) {
                // A server that can't be read is shown, with the reason, under All servers.
                final MenuItem serverItem = new MenuItem(serverName);
                serverItem.setMnemonicParsing(false);
                serverItem.setOnAction(ignoredEvent -> askToSwitch(entry.id()));
                switchMenu.getItems().add(serverItem);
            }
        }
        if (!switchMenu.getItems().isEmpty()) {
            switchMenu.getItems().add(new SeparatorMenuItem());
        }
        final MenuItem addItem = new MenuItem("Add a server\u2026");
        addItem.setOnAction(ignoredEvent -> navigation.addServer().run());
        final MenuItem allItem = new MenuItem("All servers\u2026");
        allItem.setOnAction(ignoredEvent -> navigation.openServers().run());
        switchMenu.getItems().addAll(addItem, allItem);
    }

    /**
     * Makes another server the active one (#42). When one runs, asks first, stops it, which
     * saves its world, and starts the other. Nothing changes when the stop fails.
     *
     * @param wantedId the server to switch to, by folder name
     */
    public void askToSwitch(final String wantedId) {
        if (isBusy()) {
            return;
        }
        // The RAM a moment ago was chosen for the server that is still the active one.
        final Optional<Integer> pendingMemoryChoice = memoryControl.takePendingChoice();
        setBusy("switching");
        backgroundTaskRunner.runInBackground(() -> runSafely(() -> savePendingMemory(pendingMemoryChoice)
                .flatMap(ignoredSave -> swapService().prepareSwap(wantedId))), questionResult -> {
                    if (questionResult.isFailure()) {
                        setBusy("");
                        errorReporter.reportError(questionResult.getError());
                    } else if (questionResult.getValue().isRunning() && !confirmSwap(questionResult.getValue())) {
                        setBusy("");
                    } else {
                        swapServers(questionResult.getValue());
                    }
                });
    }

    private boolean confirmSwap(final SwapQuestion question) {
        final Alert swapDialog = new Alert(Alert.AlertType.CONFIRMATION);
        swapDialog.initOwner(titleLabel.getScene().getWindow());
        swapDialog.setTitle("Switch server");
        swapDialog.setHeaderText("Stop " + question.currentName() + " and start " + question.wantedName() + "?");
        swapDialog.setContentText((question.playersLine().isBlank() ? "" : question.playersLine() + "\n\n")
                + "The world is saved first. Friends keep the same address, and need the other server's pack.");
        final ButtonType swapButtonType = new ButtonType("Stop and switch", ButtonBar.ButtonData.OK_DONE);
        swapDialog.getButtonTypes().setAll(swapButtonType, ButtonType.CANCEL);
        return swapDialog.showAndWait().filter(answer -> answer == swapButtonType).isPresent();
    }

    private void swapServers(final SwapQuestion question) {
        setBusy(question.isRunning() ? "stopping " + question.currentName() : "switching");
        backgroundTaskRunner.runInBackground(() -> runSafely(() -> {
            final OperationResult<ServerProfile> previousResult = profileStore.loadActiveProfile();
            return swapService().swapTo(question.wantedId()).map(ignoredServer -> previousResult);
        }), swapResult -> {
            setBusy("");
            refreshActiveServer();
            memoryControl.refresh();
            if (swapResult.isFailure()) {
                errorReporter.reportError(swapResult.getError());
                return;
            }
            appendToLog("[ServerCraft] Switched to " + question.wantedName() + ".");
            // The other server has its own players, whether or not this screen saw a stop in between.
            whitelistAppliedForThisRun = false;
            lastSeenState = ServerRuntimeState.STOPPED;
            stoppedServer = question.isRunning() && swapResult.getValue().isSuccess()
                    ? Optional.of(swapResult.getValue().getValue())
                    : Optional.empty();
            showSwitchBack(question.wantedName());
            if (question.isRunning()) {
                startServer();
            }
        });
    }

    /** Until the new server runs, the one that ran before is one click away. */
    private void showSwitchBack(final String currentName) {
        switchBackRow.setVisible(stoppedServer.isPresent());
        stoppedServer.ifPresent(server -> {
            switchBackLabel.setText(server.name() + " is stopped and saved. " + currentName
                    + " isn't running yet; its first start can take several minutes.");
            switchBackButton.setText("Switch back");
            switchBackButton.setOnAction(ignoredEvent -> askToSwitch(server.id()));
        });
    }

    private OperationResult<Void> savePendingMemory(final Optional<Integer> pendingMemoryChoice) {
        return pendingMemoryChoice.isPresent()
                ? new ServerMemoryService(profileStore, memoryService, System.getenv())
                        .saveMemoryChoice(pendingMemoryChoice)
                : OperationResult.success(null);
    }

    private ServerSwapService swapService() {
        final ContainerCommandService commandService = containerCommands();
        return new ServerSwapService(profileStore, profilePackService,
                new ProfileSwitchService(profileStore, commandService::isContainerRunning,
                        new ComposeWriterService(isLinux()), memoryService, profilePackService, System.getenv()),
                commandService);
    }

    /**
     * Shows whether the server starts on its own. It can always be turned off once on,
     * but only turned on when ServerCraft knows its launcher.
     */
    private void refreshBootStartState() {
        backgroundTaskRunner.runInBackground(
                () -> runSafely(bootStartService::readBootStartState), stateResult -> {
                    if (stateResult.isFailure()) {
                        bootStartCheckBox.setDisable(true);
                        bootStartCheckBox.setTooltip(new Tooltip(stateResult.getError().getErrorMessage()));
                        return;
                    }
                    showBootStartState(stateResult.getValue());
                });
    }

    private void showBootStartState(final BootStartState state) {
        bootStartCheckBox.setSelected(state.isEnabled());
        bootStartCheckBox.setDisable(!state.isAvailable() && !state.isEnabled());
        final String startMoment = bootStartService.getPlatform() == BootPlatform.LINUX
                ? "when this PC boots, before anyone logs in"
                : "when you log in";
        bootStartCheckBox.setTooltip(new Tooltip(state.isAvailable() || state.isEnabled()
                ? "Starts the server and its playit.gg tunnel " + startMoment
                        + ", then syncs the whitelist. Stop here still stops it; this switch only"
                        + " decides whether it comes back on its own."
                : state.unavailableReason()));
    }

    /**
     * The user flipped the switch: put the entry in place or take it away off the UI
     * thread, and put the box back if that failed.
     */
    private void changeBootStart() {
        final boolean isTurningOn = bootStartCheckBox.isSelected();
        bootStartCheckBox.setDisable(true);
        backgroundTaskRunner.runInBackground(() -> runSafely(() -> isTurningOn
                ? bootStartService.enableBootStart()
                : bootStartService.disableBootStart()), changeResult -> {
                    if (changeResult.isFailure()) {
                        errorReporter.reportError(changeResult.getError());
                    } else {
                        appendToLog("[ServerCraft] " + changeResult.getValue());
                    }
                    refreshBootStartState();
                });
    }

    /**
     * Shows what friends type, from the settings; without one, says how to get one.
     */
    private void refreshShareAddress() {
        backgroundTaskRunner.runInBackground(() -> profileStore.loadActiveProfile().map(activeProfile -> new ShareInfo(
                activeProfile.settings().tunnelAddresses().gameAddress(),
                playitKeyFileService.isKeyStored(
                        profileStore.getHostPaths(activeProfile).getPlayitSecretKeyFile()))), shareResult -> {
            if (shareResult.isFailure()) {
                return;
            }
            final ShareInfo shareInfo = shareResult.getValue();
            isTunnelConfigured = shareInfo.isTunnelKeyStored();
            shareAddressLabel.getStyleClass().removeAll(FIELD_NOTE_STYLE);
            if (shareInfo.gameAddress().isPresent()) {
                shareAddressLabel.setText(shareInfo.gameAddress().get());
                copyAddressButton.setVisible(true);
            } else {
                shareAddressLabel.setText(isTunnelConfigured
                        ? "add the address friends type in Settings"
                        : "not set up. Only players on your network can join; see Settings.");
                shareAddressLabel.getStyleClass().add(FIELD_NOTE_STYLE);
                copyAddressButton.setVisible(false);
            }
            if (!isTunnelConfigured) {
                tunnelStateLabel.setVisible(false);
            }
        });
    }

    /**
     * What the share row shows, read off the UI thread.
     */
    private record ShareInfo(Optional<String> gameAddress, boolean isTunnelKeyStored) {
    }

    private void copyShareAddress() {
        copyText(shareAddressLabel.getText(), copyAddressButton, COPY_ADDRESS_TEXT);
    }

    private void copyJoinText() {
        final JoinTextService joinTextService = new JoinTextService(new ModClassificationService(Optional.of(
                appPaths.getConfigDirectory().resolve(ModClassificationService.OWNER_SIDES_FILE_NAME))));
        runCommand(() -> profileStore.loadActiveProfile()
                        .flatMap(profilePackService::ensurePack)
                        .flatMap(joinTextService::createJoinText),
                joinText -> copyText(joinText, copyJoinTextButton, COPY_JOIN_TEXT));
    }

    private static void copyText(final String text, final Button pressedButton, final String usualLabel) {
        final ClipboardContent clipboardContent = new ClipboardContent();
        clipboardContent.putString(text);
        Clipboard.getSystemClipboard().setContent(clipboardContent);
        pressedButton.setText("Copied \u2713");
        final PauseTransition resetDelay = new PauseTransition(Duration.seconds(2));
        resetDelay.setOnFinished(ignoredEvent -> pressedButton.setText(usualLabel));
        resetDelay.play();
    }

    /**
     * While the server runs with a tunnel configured, says whether the agent is up: a
     * stopped agent is exactly why friends would time out.
     */
    private void refreshTunnelState(final ServerRuntimeState serverState) {
        if (!isTunnelConfigured || serverState == ServerRuntimeState.STOPPED
                || serverState == ServerRuntimeState.UNAVAILABLE) {
            tunnelStateLabel.setVisible(false);
            return;
        }
        backgroundTaskRunner.runInBackground(
                () -> runSafely(() -> containerCommands().isTunnelAgentRunning()),
                agentResult -> {
                    final boolean isAgentRunning = agentResult.isSuccess() && agentResult.getValue();
                    tunnelStateLabel.getStyleClass().removeAll(CHECK_FOUND_STYLE, CHECK_PROBLEM_STYLE);
                    tunnelStateLabel.getStyleClass().add(isAgentRunning ? CHECK_FOUND_STYLE : CHECK_PROBLEM_STYLE);
                    tunnelStateLabel.setText(isAgentRunning
                            ? "\u2713 playit.gg tunnel running"
                            : "\u26a0 playit.gg tunnel not running: Stop, then Start");
                    tunnelStateLabel.setVisible(true);
                });
    }

    @Override
    public void onScreenHidden() {
        stopStatusRefresh();
        closeLogTailer();
    }

    /**
     * Called when the app closes, whatever screen was showing.
     */
    public void closeResources() {
        stopStatusRefresh();
        closeLogTailer();
    }

    private void refreshRuntime() {
        backgroundTaskRunner.runInBackground(runtimeService::detectRuntime, detectionResult -> {
            if (detectionResult.isFailure()) {
                errorReporter.reportError(detectionResult.getError());
            }
            final RuntimeDetection detection = detectionResult.isSuccess()
                    ? detectionResult.getValue()
                    : new RuntimeDetection(false, false, "none", "", List.of(), "", "");
            composeCommand = detection.composeCommand();
            if (!detection.isAvailable()) {
                statusLabel.setText("no container runtime found");
            } else if (!detection.isEngineRunning()) {
                statusLabel.setText(ENGINE_NOT_RUNNING_STATUS);
            } else {
                statusLabel.setText("runtime: " + detection.runtimeName());
            }
            setStatusTone(detection.isEngineRunning() ? STATUS_STOPPED_STYLE : STATUS_PROBLEM_STYLE);
            if (detection.isAvailable()) {
                // Keeps asking while the engine is down, so the window recovers by itself.
                startStatusRefresh();
                if (detection.isEngineRunning()) {
                    startLogTailer();
                }
                memoryControl.refresh();
            }
        });
    }

    private void startStatusRefresh() {
        stopStatusRefresh();
        refreshStatus();
        statusRefreshTimeline = new Timeline(
                new KeyFrame(STATUS_REFRESH_PERIOD, ignoredEvent -> refreshStatus()));
        statusRefreshTimeline.setCycleCount(Timeline.INDEFINITE);
        statusRefreshTimeline.play();
    }

    private void stopStatusRefresh() {
        if (statusRefreshTimeline != null) {
            statusRefreshTimeline.stop();
            statusRefreshTimeline = null;
        }
    }

    private void refreshStatus() {
        runCommand(statusService()::getServerStatus, this::showStatus);
    }

    private void showStatus(final ServerStatusDetail status) {
        if (isBusy()) {
            showBusyStatus();
        } else {
            statusLabel.setText(switch (status.state()) {
                case RUNNING -> "running";
                case STARTING -> "starting up";
                case STOPPED -> status.isConfigured() ? "stopped" : "not set up yet";
                case UNAVAILABLE -> ENGINE_NOT_RUNNING_STATUS;
            });
            setStatusTone(switch (status.state()) {
                case RUNNING -> STATUS_RUNNING_STYLE;
                case STARTING -> STATUS_STARTING_STYLE;
                case STOPPED -> STATUS_STOPPED_STYLE;
                case UNAVAILABLE -> STATUS_PROBLEM_STYLE;
            });
            if (status.state() == ServerRuntimeState.RUNNING) {
                startLog = Optional.empty();
                stoppedServer = Optional.empty();
                switchBackRow.setVisible(false);
            }
        }
        playersLabel.setText(status.playersLine().isBlank() ? "-" : status.playersLine());
        memoryLabel.setText(status.memoryUsage().isBlank() ? "-" : status.memoryUsage());
        if (status.state() == ServerRuntimeState.RUNNING
                && lastSeenState != ServerRuntimeState.RUNNING) {
            applyWhitelistAndOps();
        }
        if (status.state() == ServerRuntimeState.STOPPED) {
            whitelistAppliedForThisRun = false;
        }
        followLogWhileEngineAnswers(status);
        lastSeenState = status.state();
        refreshTunnelState(status.state());
        final boolean serverIsActive = status.state() == ServerRuntimeState.RUNNING
                || status.state() == ServerRuntimeState.STARTING;
        memoryControl.setServerActive(serverIsActive);
        if (status.state() == ServerRuntimeState.STOPPED) {
            // The suggestion follows free RAM, so keep it current while stopped.
            memoryControl.refresh();
        }
        startButton.setDisable(isBusy() || serverIsActive || composeCommand.isEmpty());
        stopButton.setDisable(isBusy() || !status.isConfigured()
                || status.state() == ServerRuntimeState.STOPPED
                || status.state() == ServerRuntimeState.UNAVAILABLE);
        restartButton.setDisable(isBusy() || serverIsActive || composeCommand.isEmpty()
                || status.state() == ServerRuntimeState.UNAVAILABLE);
    }

    /**
     * The log tail ends when the engine goes away, so it is dropped then and started
     * again once the engine answers. The log says why once, not at every refresh. A
     * status that arrives after the screen was hidden starts nothing.
     */
    private void followLogWhileEngineAnswers(final ServerStatusDetail status) {
        if (status.state() == ServerRuntimeState.UNAVAILABLE) {
            closeLogTailer();
            if (lastSeenState != ServerRuntimeState.UNAVAILABLE) {
                appendToLog("[ServerCraft] " + status.summary());
            }
        } else if (status.isConfigured() && logTailer == null && statusRefreshTimeline != null) {
            startLogTailer();
        }
    }

    /**
     * Getting ready can take minutes (download, unpack) while the server still counts as
     * stopped, and so can a switch. A second one in that time would write the same files at
     * once.
     *
     * @param text what is happening, for the status; blank when it is done
     */
    private void setBusy(final String text) {
        busyText = text;
        switchMenu.setDisable(isBusy());
        settingsButton.setDisable(isBusy());
        switchBackButton.setDisable(isBusy());
        if (isBusy()) {
            startButton.setDisable(true);
            stopButton.setDisable(true);
            restartButton.setDisable(true);
            showBusyStatus();
        } else {
            refreshStatus();
        }
    }

    private boolean isBusy() {
        return !busyText.isEmpty();
    }

    private void showBusyStatus() {
        statusLabel.setText(busyText);
        setStatusTone(STATUS_STARTING_STYLE);
    }

    private void startServer() {
        setBusy(GETTING_READY_TEXT);
        instanceChangeControl.refresh();
        final Optional<Integer> pendingMemoryChoice = memoryControl.takePendingChoice();
        backgroundTaskRunner.runInBackground(() -> {
            final OperationResult<Void> saveResult = savePendingMemory(pendingMemoryChoice);
            if (saveResult.isFailure()) {
                return OperationResult.failure(saveResult.getError());
            }
            // Read once here and carried through, so the check, the files and the start are all
            // the same server's.
            final OperationResult<ServerProfile> profileResult =
                    profileStore.loadActiveProfile().flatMap(profilePackService::ensurePack);
            if (profileResult.isFailure()) {
                return OperationResult.failure(profileResult.getError());
            }
            final ServerProfile activeProfile = profileResult.getValue();
            return new PreflightService(runtimeService, envFileService, memoryService)
                    .runPreflight(activeProfile.settings(), activeProfile.getPackDefinition(),
                            profileStore.getHostPaths(activeProfile))
                    .map(preflightReport -> new StartCheck(activeProfile, preflightReport));
        }, startCheckResult -> {
            if (startCheckResult.isFailure()) {
                setBusy("");
                errorReporter.reportError(startCheckResult.getError());
                return;
            }
            final PreflightReport preflightReport = startCheckResult.getValue().preflightReport();
            if (!preflightReport.isStartable()) {
                setBusy("");
                errorReporter.reportError(preflightBlockedError(preflightReport));
                return;
            }
            if (!preflightReport.getWarnings().isEmpty() && !confirmWarnings(preflightReport)) {
                setBusy("");
                return;
            }
            proceedToStart(startCheckResult.getValue().profile());
        });
    }

    /**
     * What Start did in the background, for the log: the heap and the voice chat note.
     */
    private record StartOutcome(MemoryAllocation memory, String voiceNote) {
    }

    /**
     * The server Start read and what preflight found, carried from the background
     * check to the confirmation on the UI thread.
     */
    private record StartCheck(ServerProfile profile, PreflightReport preflightReport) {
    }

    private boolean confirmWarnings(final PreflightReport preflightReport) {
        final StringBuilder warningText = new StringBuilder("Starting anyway?");
        for (final PreflightIssue warningIssue : preflightReport.getWarnings()) {
            warningText.append("\n- ").append(warningIssue.message());
            if (!warningIssue.hint().isBlank()) {
                warningText.append(" ").append(warningIssue.hint());
            }
        }
        final Alert confirmDialog = new Alert(Alert.AlertType.CONFIRMATION);
        confirmDialog.setTitle("Start with a warning");
        confirmDialog.setHeaderText(warningText.toString());
        confirmDialog.getButtonTypes().setAll(ButtonType.YES, ButtonType.NO);
        return confirmDialog.showAndWait().filter(answer -> answer == ButtonType.YES).isPresent();
    }

    private void proceedToStart(final ServerProfile profile) {
        final ServerSettings settings = profile.settings();
        final ResolvedPack pack = profile.pack().orElseThrow();
        final HostPaths hostPaths = profileStore.getHostPaths(profile);
        final String runtimeBinary = composeCommand.isEmpty() ? "" : composeCommand.getFirst();
        backgroundTaskRunner.runInBackground(() -> {
            final OperationResult<String> keyResult =
                    envFileService.readCurseForgeApiKey(hostPaths.serverDataDirectory().resolve(".env"));
            if (keyResult.isFailure()) {
                return OperationResult.failure(keyResult.getError());
            }
            final OperationResult<Path> zipResult = new CurseForgeFileService(keyResult.getValue())
                    .ensureServerFilesZip(pack.definition(), hostPaths);
            if (zipResult.isFailure()) {
                return OperationResult.failure(zipResult.getError());
            }
            final OperationResult<ServerFilesUnpackOutcome> unpackResult = new ServerFilesUnpackService(hostPaths)
                    .unpackServerFiles(zipResult.getValue(),
                            progressLine -> appendToLog("[ServerCraft] " + progressLine));
            if (unpackResult.isFailure()) {
                return OperationResult.failure(unpackResult.getError());
            }
            final OperationResult<MemoryAllocation> memoryResult = new StartPreparationService(
                    hostPaths, new ComposeWriterService(isLinux()), memoryService, System.getenv())
                    .prepareComposeFile(settings, pack, OptionalInt.empty());
            if (memoryResult.isFailure()) {
                return OperationResult.failure(memoryResult.getError());
            }
            // After the unpack: the pack has its own voice chat config, which would replace the address.
            // A voice address that can't be set is a warning, never a reason not to start.
            final OperationResult<String> voiceResult = new VoiceChatAddressService(
                    hostPaths, HostNameResolver.createSystemResolver(), commandRunner, runtimeBinary)
                    .applyVoiceTunnelAddress(
                            pack.definition().hasVoiceChat(),
                            settings.tunnelAddresses().voiceAddress());
            final String voiceNote = voiceResult.isSuccess()
                    ? voiceResult.getValue()
                    : "\u26a0 " + voiceResult.getError().getErrorTitle() + ": "
                            + voiceResult.getError().getErrorMessage() + " "
                            + voiceResult.getError().getSuggestedAction();
            return containerCommands().startServer()
                    .map(ignoredStart -> new StartOutcome(memoryResult.getValue(), voiceNote));
        }, startResult -> {
            if (startResult.isFailure()) {
                errorReporter.reportError(startResult.getError());
            } else {
                startLog = pack.definition().serverFiles().isBuiltHere()
                        ? Optional.of(new ArrayList<>()) : Optional.empty();
                final MemoryAllocation memory = startResult.getValue().memory();
                appendToLog("[ServerCraft] Starting with " + memory.gigabytes()
                        + " GB of RAM (" + memory.reason() + ").");
                if (!startResult.getValue().voiceNote().isBlank()) {
                    appendToLog("[ServerCraft] " + startResult.getValue().voiceNote());
                }
                settings.tunnelAddresses().gameAddress().ifPresent(gameAddress -> appendToLog(
                        "[ServerCraft] Friends join at " + gameAddress + "."));
            }
            setBusy("");
            startLogTailer();
        });
    }

    /** Shows the mods of a server whose files were built here, and builds them again (#43). */
    private void rebuildServer(final String serverId) {
        new ServerRebuildFlow(rebuildService, backgroundTaskRunner, errorReporter).startRebuild(
                serverId, titleLabel.getScene().getWindow(), this::setBusy, rebuiltText -> {
                    appendToLog("[ServerCraft] " + rebuiltText
                            + " They are put in place the next time you press Start.");
                    instanceChangeControl.refresh();
                });
    }

    /**
     * Watches a start of server files ServerCraft built: one mod in the wrong place is
     * enough to stop it, and the log then says which (#43).
     */
    private void watchStart(final String logLine) {
        if (startLog.isEmpty()) {
            return;
        }
        final List<String> logLines = startLog.get();
        logLines.add(logLine);
        if (logLines.size() > MAXIMUM_LOG_LINES) {
            logLines.removeFirst();
        }
        if (startFailureService.isServerEndedLine(logLine)) {
            startLog = Optional.empty();
            explainFailedStart(List.copyOf(logLines));
        }
    }

    private void explainFailedStart(final List<String> logLines) {
        backgroundTaskRunner.runInBackground(() -> runSafely(() -> profileStore.loadActiveProfile()
                .map(server -> new FailedStart(server, startFailureService.diagnose(
                        logLines,
                        server.pack().orElseThrow(),
                        profileStore.getHostPaths(server)
                                .getServerFilesZip(server.getPackDefinition().serverFiles()),
                        rebuildService.findLeftOutJars(server.id()))))), failureResult -> {
                            if (failureResult.isFailure()) {
                                errorReporter.reportError(failureResult.getError());
                                return;
                            }
                            final FailedStart failedStart = failureResult.getValue();
                            failedStart.failure().ifPresentOrElse(
                                    failure -> offerFix(failedStart.server(), failure),
                                    () -> appendToLog("[ServerCraft] The server stopped before it was ready."
                                            + " The lines above say why; press Stop to end the attempts."));
                        });
    }

    /** A start that failed: the server and what the log says about it. */
    private record FailedStart(ServerProfile server, Optional<StartFailure> failure) {
    }

    private void offerFix(final ServerProfile server, final StartFailure failure) {
        appendToLog("[ServerCraft] The server couldn't start. " + failure.explanation());
        final Alert fixDialog = new Alert(Alert.AlertType.CONFIRMATION);
        fixDialog.initOwner(titleLabel.getScene().getWindow());
        fixDialog.setTitle("The server couldn't start");
        fixDialog.setHeaderText(failure.explanation());
        fixDialog.setContentText(failure.fix() == StartFailure.Fix.LEAVE_OUT
                ? "ServerCraft can take it off the server. It stays in your own game."
                : "ServerCraft can put it on the server from your instance.");
        final ButtonType fixButtonType = new ButtonType(
                failure.fix().getButtonText(), ButtonBar.ButtonData.OK_DONE);
        fixDialog.getButtonTypes().setAll(fixButtonType, ButtonType.CANCEL);
        if (fixDialog.showAndWait().filter(answer -> answer == fixButtonType).isEmpty()) {
            appendToLog("[ServerCraft] Nothing was changed. Press Stop, or the server keeps trying to start.");
            return;
        }
        setBusy("changing the mods");
        backgroundTaskRunner.runInBackground(() -> runSafely(() -> containerCommands().stopServer()
                .flatMap(ignoredStop -> failure.fix() == StartFailure.Fix.LEAVE_OUT
                        ? rebuildService.leaveOutMods(server.id(), failure.mods())
                        : rebuildService.putBackMods(server.id(), failure.mods()))), fixResult -> {
                            setBusy("");
                            if (fixResult.isFailure()) {
                                errorReporter.reportError(fixResult.getError());
                                return;
                            }
                            appendToLog("[ServerCraft] " + fixResult.getValue());
                            startServer();
                        });
    }

    private static UserFacingError preflightBlockedError(final PreflightReport report) {
        final StringBuilder message = new StringBuilder("Before Start:");
        for (final PreflightIssue issue : report.getBlockingIssues()) {
            message.append("\n- ").append(issue.message());
        }
        final StringBuilder hints = new StringBuilder();
        for (final PreflightIssue issue : report.getBlockingIssues()) {
            if (!issue.hint().isBlank()) {
                hints.append(issue.hint()).append(' ');
            }
        }
        return new UserFacingError(
                "Start is blocked",
                message.toString(),
                "",
                hints.isEmpty() ? "Fix what the messages list, then press Start again."
                        : hints.toString().trim());
    }

    /**
     * The launcher's lists are the source of truth for who may join and who is an
     * operator. The moment the server answers the console (and again whenever this
     * screen comes back while it runs, e.g. after Settings), the server's whitelist and
     * operators are brought in line: missing names added, extra names removed.
     */
    private void applyWhitelistAndOps() {
        if (whitelistAppliedForThisRun) {
            return;
        }
        whitelistAppliedForThisRun = true;
        final OperationResult<ServerProfile> profileResult = profileStore.loadActiveProfile();
        if (profileResult.isFailure()) {
            errorReporter.reportError(profileResult.getError());
            return;
        }
        final ServerProfile activeProfile = profileResult.getValue();
        final ServerSettings settings = activeProfile.settings();
        final ContainerCommandService commandService = containerCommands();
        final PlayerListSyncService syncService = new PlayerListSyncService(
                profileStore.getHostPaths(activeProfile).serverWorldDirectory(), commandService::sendConsoleCommand);
        runCommand(() -> syncService.syncPlayerLists(settings.whitelistedPlayers(), settings.operators()),
                commandReports -> {
                    if (commandReports.isEmpty()) {
                        appendToLog("[ServerCraft] Whitelist and operators already match the settings.");
                        return;
                    }
                    commandReports.forEach(commandReport -> appendToLog("[ServerCraft] " + commandReport));
                });
    }

    private void sendConsoleCommand() {
        final String consoleCommand = consoleField.getText().trim();
        if (consoleCommand.isEmpty()) {
            return;
        }
        consoleField.clear();
        runCommand(() -> containerCommands().sendConsoleCommand(consoleCommand), answer -> {
            appendToLog("> " + consoleCommand);
            appendToLog(answer.isBlank() ? "(no answer)" : answer);
        });
    }

    private <T> void runCommand(
            final Supplier<OperationResult<T>> command, final Consumer<T> onSuccess) {
        backgroundTaskRunner.runInBackground(
                () -> runSafely(command),
                result -> {
                    if (result.isFailure()) {
                        errorReporter.reportError(result.getError());
                        return;
                    }
                    onSuccess.accept(result.getValue());
                });
    }

    private static <T> OperationResult<T> runSafely(final Supplier<OperationResult<T>> command) {
        try {
            final OperationResult<T> commandResult = command.get();
            return commandResult == null
                    ? OperationResult.failure(UserFacingError.fromUnexpectedThrowable(
                            new IllegalStateException("a command returned null instead of a result")))
                    : commandResult;
        } catch (final Throwable unexpectedFailure) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(unexpectedFailure));
        }
    }

    private ContainerCommandService containerCommands() {
        return new ContainerCommandService(
                commandRunner, composeCommand, appPaths.getDataDirectory().resolve("compose.yaml"));
    }

    private ServerStatusService statusService() {
        return new ServerStatusService(profileStore, containerCommands());
    }

    private void startLogTailer() {
        closeLogTailer();
        final OperationResult<ServerLogTailer> tailerResult =
                containerCommands().followServerLog(this::showServerLogLine);
        if (tailerResult.isSuccess()) {
            logTailer = tailerResult.getValue();
        }
    }

    private void closeLogTailer() {
        if (logTailer != null) {
            logTailer.close();
            logTailer = null;
        }
    }

    private void showServerLogLine(final String logLine) {
        javafx.application.Platform.runLater(() -> {
            appendToLog(logLine);
            watchStart(logLine);
        });
    }

    private void appendToLog(final String logLine) {
        if (!javafx.application.Platform.isFxApplicationThread()) {
            javafx.application.Platform.runLater(() -> appendToLog(logLine));
            return;
        }
        logArea.appendText(logLine + "\n");
        logLineCount++;
        if (logLineCount > MAXIMUM_LOG_LINES) {
            final int firstLineEnd = logArea.getText().indexOf('\n');
            if (firstLineEnd >= 0) {
                logArea.deleteText(0, firstLineEnd + 1);
                logLineCount--;
            }
        }
        logArea.setScrollTop(Double.MAX_VALUE);
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }
}
