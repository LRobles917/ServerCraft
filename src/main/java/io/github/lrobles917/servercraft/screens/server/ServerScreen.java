package io.github.lrobles917.servercraft.screens.server;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Supplier;

import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Screen;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.download.CurseForgeFileService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.runtime.ContainerRuntimeService;
import io.github.lrobles917.servercraft.runtime.ProcessCommandRunner;
import io.github.lrobles917.servercraft.runtime.RuntimeDetection;
import io.github.lrobles917.servercraft.screens.setup.SetupService;
import io.github.lrobles917.servercraft.server.ContainerCommandService;
import io.github.lrobles917.servercraft.server.PlayerListSyncService;
import io.github.lrobles917.servercraft.server.PreflightIssue;
import io.github.lrobles917.servercraft.server.PreflightReport;
import io.github.lrobles917.servercraft.server.PreflightService;
import io.github.lrobles917.servercraft.server.ServerLogTailer;
import io.github.lrobles917.servercraft.server.ServerRuntimeState;
import io.github.lrobles917.servercraft.server.ServerStatusDetail;
import io.github.lrobles917.servercraft.server.ServerStatusService;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.SettingsFileService;
import io.github.lrobles917.servercraft.ui.ThemeSwitcher;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * The server screen: status, players and memory, the RAM control (#10), Start, Stop
 * and Restart, a live log pane that follows the container log, and a console line that
 * talks over RCON. Every container call runs off the UI thread; a failure becomes a
 * dialog plus a log entry, and a preflight warning asks for a confirmation instead of
 * stopping Start (#10).
 */
public final class ServerScreen extends Screen {

    private static final int MAXIMUM_LOG_LINES = 2000;
    private static final Duration STATUS_REFRESH_PERIOD = Duration.seconds(10);
    private static final String STATUS_RUNNING_STYLE = "status-running";
    private static final String STATUS_STARTING_STYLE = "status-starting";
    private static final String STATUS_STOPPED_STYLE = "status-stopped";
    private static final String STATUS_PROBLEM_STYLE = "status-problem";

    private final AppPathsService appPaths;
    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;
    private final Runnable openSetup;
    private final ThemeSwitcher themeSwitcher;

    private final CommandRunner commandRunner = new ProcessCommandRunner();
    private final ContainerRuntimeService runtimeService =
            new ContainerRuntimeService(commandRunner);
    private final SettingsFileService settingsFileService = new SettingsFileService();
    private final MemoryAllocationService memoryService = new MemoryAllocationService();
    private final EnvFileService envFileService = new EnvFileService();
    private final HostPaths hostPaths;

    private final Label statusLabel = new Label("checking\u2026");
    private final Label playersLabel = new Label("-");
    private final Label memoryLabel = new Label("-");
    private final Slider memorySlider = new Slider(4, 12, 8);
    private final Label memoryReasonLabel = new Label("");
    private final Button startButton = new Button("Start");
    private final Button stopButton = new Button("Stop");
    private final Button restartButton = new Button("Restart");
    private final TextArea logArea = new TextArea();
    private final TextField consoleField = new TextField();
    private final Button sendConsoleButton = new Button("Send");
    private final Button settingsButton = new Button("Settings\u2026");

    private Timeline statusRefreshTimeline;
    private ServerLogTailer logTailer;
    private int logLineCount;
    private List<String> composeCommand = List.of();
    private ServerRuntimeState lastSeenState = ServerRuntimeState.STOPPED;
    private boolean whitelistAppliedForThisRun;

    /**
     * @param appPaths            the per-OS paths the generated server lives in
     * @param backgroundTaskRunner runs every container call off the UI thread
     * @param errorReporter       where failures are reported
     * @param themeSwitcher       makes the moon/sun theme button in the header
     * @param openSetup           shows the setup screen
     */
    public ServerScreen(
            final AppPathsService appPaths,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter,
            final ThemeSwitcher themeSwitcher,
            final Runnable openSetup) {
        super("ServerCraft");
        this.appPaths = appPaths;
        this.backgroundTaskRunner = backgroundTaskRunner;
        this.errorReporter = errorReporter;
        this.openSetup = openSetup;
        this.themeSwitcher = themeSwitcher;
        this.hostPaths = new HostPaths(appPaths.getDataDirectory(), appPaths.getCacheDirectory());
    }

    @Override
    protected Parent createRootNode() {
        logArea.setEditable(false);
        logArea.setWrapText(true);
        logArea.getStyleClass().add("server-log");
        consoleField.setPromptText("Console command, e.g. list or say hello");
        settingsButton.setOnAction(ignoredEvent -> openSetup.run());
        startButton.setOnAction(this::startServer);
        stopButton.setOnAction(ignoredEvent ->
                runCommand(() -> containerCommands().stopServer(), ignoredStop -> refreshStatus()));
        restartButton.setOnAction(ignoredEvent ->
                runCommand(() -> containerCommands().restartServer(), ignoredRestart -> refreshStatus()));
        sendConsoleButton.setOnAction(ignoredEvent -> sendConsoleCommand());
        consoleField.setOnAction(ignoredEvent -> sendConsoleCommand());
        memorySlider.setShowTickLabels(true);
        memorySlider.setMajorTickUnit(1);
        memorySlider.setMinorTickCount(0);
        memorySlider.setSnapToTicks(true);
        memorySlider.valueChangingProperty().addListener((observable, wasChanging, isChanging) -> {
            if (!isChanging) {
                saveMemoryChoice((int) Math.round(memorySlider.getValue()));
            }
        });
        final Button useSuggestedButton = new Button("Use suggested");
        useSuggestedButton.setOnAction(ignoredEvent -> saveMemoryChoice(null));
        startButton.getStyleClass().add("primary-button");
        statusLabel.getStyleClass().add("status-pill");
        setStatusTone(STATUS_STOPPED_STYLE);

        final Label titleLabel = new Label("ServerCraft");
        titleLabel.getStyleClass().add("screen-title");
        final Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        final HBox headerRow = new HBox(12, titleLabel, statusLabel, headerSpacer,
                themeSwitcher.createToggleButton(), settingsButton);
        headerRow.getStyleClass().add("server-row");

        final Label playersHeading = new Label("Online:");
        playersHeading.getStyleClass().add("server-label");
        final Label memoryHeading = new Label("Container memory:");
        memoryHeading.getStyleClass().add("server-label");
        final HBox statusRow = new HBox(8, playersHeading, playersLabel,
                createRowGap(), memoryHeading, memoryLabel);
        statusRow.getStyleClass().add("server-row");
        final HBox controlRow = new HBox(10, startButton, stopButton, restartButton);
        controlRow.getStyleClass().add("server-row");
        final VBox serverCard = createCard("SERVER", controlRow, statusRow);

        memoryReasonLabel.getStyleClass().add("field-note");
        memoryReasonLabel.setWrapText(true);
        HBox.setHgrow(memorySlider, Priority.ALWAYS);
        final HBox memoryRow = new HBox(12, memorySlider, useSuggestedButton);
        memoryRow.getStyleClass().add("server-row");
        final VBox memoryCard = createCard("SERVER RAM (GB)", memoryRow, memoryReasonLabel);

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
        refreshRuntime();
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
                    : new RuntimeDetection(false, "none", "", List.of(), "");
            composeCommand = detection.composeCommand();
            statusLabel.setText(detection.isAvailable()
                    ? "runtime: " + detection.runtimeName()
                    : "no container runtime found");
            setStatusTone(detection.isAvailable() ? STATUS_STOPPED_STYLE : STATUS_PROBLEM_STYLE);
            if (detection.isAvailable()) {
                startStatusRefresh();
                startLogTailer();
                refreshMemoryControl();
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
        statusLabel.setText(switch (status.state()) {
            case RUNNING -> "running";
            case STARTING -> "starting up";
            case STOPPED -> status.isConfigured() ? "stopped" : "not set up yet";
            case UNAVAILABLE -> "container runtime not reachable";
        });
        setStatusTone(switch (status.state()) {
            case RUNNING -> STATUS_RUNNING_STYLE;
            case STARTING -> STATUS_STARTING_STYLE;
            case STOPPED -> STATUS_STOPPED_STYLE;
            case UNAVAILABLE -> STATUS_PROBLEM_STYLE;
        });
        playersLabel.setText(status.playersLine().isBlank() ? "-" : status.playersLine());
        memoryLabel.setText(status.memoryUsage().isBlank() ? "-" : status.memoryUsage());
        if (status.state() == ServerRuntimeState.RUNNING
                && lastSeenState != ServerRuntimeState.RUNNING) {
            applyWhitelistAndOps();
        }
        if (status.state() == ServerRuntimeState.STOPPED) {
            whitelistAppliedForThisRun = false;
        }
        lastSeenState = status.state();
        final boolean serverIsActive = status.state() == ServerRuntimeState.RUNNING
                || status.state() == ServerRuntimeState.STARTING;
        memorySlider.setDisable(serverIsActive);
        startButton.setDisable(serverIsActive || composeCommand.isEmpty());
        stopButton.setDisable(!status.isConfigured()
                || status.state() == ServerRuntimeState.STOPPED
                || status.state() == ServerRuntimeState.UNAVAILABLE);
        restartButton.setDisable(serverIsActive || composeCommand.isEmpty());
    }

    private void refreshMemoryControl() {
        backgroundTaskRunner.runInBackground(() -> {
            final OperationResult<ServerSettings> settingsResult = readSettings();
            if (settingsResult.isFailure()) {
                return OperationResult.failure(settingsResult.getError());
            }
            return memoryService.resolveMemoryAllocation(
                    settingsResult.getValue().memoryGigabytes(), System.getenv(), OptionalInt.empty());
        }, memoryResult -> {
            if (memoryResult.isFailure()) {
                errorReporter.reportError(memoryResult.getError());
                return;
            }
            final MemoryAllocation memory = memoryResult.getValue();
            memorySlider.setValue(memory.gigabytes());
            memoryReasonLabel.setText(memory.reason());
        });
    }

    private void saveMemoryChoice(final Integer chosenGigabytes) {
        final OperationResult<ServerSettings> settingsResult = readSettings();
        if (settingsResult.isFailure()) {
            errorReporter.reportError(settingsResult.getError());
            return;
        }
        final ServerSettings currentSettings = settingsResult.getValue();
        final ServerSettings savedSettings = new ServerSettings(
                currentSettings.instanceDirectory(),
                chosenGigabytes == null ? Optional.empty() : Optional.of(chosenGigabytes),
                currentSettings.worldType(),
                currentSettings.gamePort(),
                currentSettings.voicePort(),
                currentSettings.motd(),
                currentSettings.whitelistedPlayers(),
                currentSettings.operators(),
                currentSettings.difficulty(),
                currentSettings.viewDistance());
        final SetupService setupService = new SetupService(appPaths, isLinux());
        backgroundTaskRunner.runInBackground(
                () -> setupService.saveSetup(savedSettings, ""),
                saveResult -> {
                    if (saveResult.isFailure()) {
                        errorReporter.reportError(saveResult.getError());
                        return;
                    }
                    refreshMemoryControl();
                });
    }

    private void startServer(final ActionEvent ignoredEvent) {
        final OperationResult<ServerSettings> settingsResult = readSettings();
        if (settingsResult.isFailure()) {
            errorReporter.reportError(settingsResult.getError());
            return;
        }
        final ServerSettings settings = settingsResult.getValue();
        backgroundTaskRunner.runInBackground(() -> new PreflightService(
                runtimeService, envFileService, memoryService, new PackResolutionService())
                .runPreflight(settings, hostPaths), preflightResult -> {
            if (preflightResult.isFailure()) {
                errorReporter.reportError(preflightResult.getError());
                return;
            }
            final PreflightReport preflightReport = preflightResult.getValue();
            if (!preflightReport.isStartable()) {
                errorReporter.reportError(preflightBlockedError(preflightReport));
                return;
            }
            if (!preflightReport.getWarnings().isEmpty() && !confirmWarnings(preflightReport)) {
                return;
            }
            proceedToStart(settings);
        });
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

    private void proceedToStart(final ServerSettings settings) {
        backgroundTaskRunner.runInBackground(() -> {
            final OperationResult<String> keyResult =
                    envFileService.readCurseForgeApiKey(hostPaths.serverDataDirectory().resolve(".env"));
            if (keyResult.isFailure()) {
                return OperationResult.failure(keyResult.getError());
            }
            final OperationResult<ResolvedPack> packResult =
                    new PackResolutionService().resolvePack(settings.instanceDirectory());
            if (packResult.isFailure()) {
                return OperationResult.failure(packResult.getError());
            }
            final OperationResult<?> zipResult = new CurseForgeFileService(keyResult.getValue())
                    .ensureServerFilesZip(
                            packResult.getValue().profile(), hostPaths.serverCacheDirectory());
            if (zipResult.isFailure()) {
                return OperationResult.failure(zipResult.getError());
            }
            return containerCommands().startServer();
        }, startResult -> {
            if (startResult.isFailure()) {
                errorReporter.reportError(startResult.getError());
            }
            refreshStatus();
            startLogTailer();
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
        final OperationResult<ServerSettings> settingsResult = readSettings();
        if (settingsResult.isFailure()) {
            errorReporter.reportError(settingsResult.getError());
            return;
        }
        final ServerSettings settings = settingsResult.getValue();
        final ContainerCommandService commandService = containerCommands();
        final PlayerListSyncService syncService = new PlayerListSyncService(
                hostPaths.getServerWorldDirectory(), commandService::sendConsoleCommand);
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
                commandRunner, composeCommand, hostPaths.serverDataDirectory().resolve("compose.yaml"));
    }

    private ServerStatusService statusService() {
        return new ServerStatusService(appPaths, containerCommands());
    }

    private OperationResult<ServerSettings> readSettings() {
        return settingsFileService.readSettings(appPaths.getConfigDirectory().resolve("server.json"));
    }

    private void startLogTailer() {
        closeLogTailer();
        final OperationResult<ServerLogTailer> tailerResult =
                containerCommands().followServerLog(this::appendToLog);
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
