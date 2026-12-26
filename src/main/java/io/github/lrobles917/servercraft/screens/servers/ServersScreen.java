package io.github.lrobles917.servercraft.screens.servers;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Screen;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.runtime.ContainerRuntimeService;
import io.github.lrobles917.servercraft.runtime.ProcessCommandRunner;
import io.github.lrobles917.servercraft.server.ContainerCommandService;
import io.github.lrobles917.servercraft.server.ServerDuplicationService;
import io.github.lrobles917.servercraft.server.WorldFolderService;
import io.github.lrobles917.servercraft.serverfiles.PackBuildService;
import io.github.lrobles917.servercraft.serverfiles.ServerFilesBuildService;
import io.github.lrobles917.servercraft.serverfiles.ServerRebuildService;
import io.github.lrobles917.servercraft.ui.ServerRebuildFlow;
import io.github.lrobles917.servercraft.ui.ThemeSwitcher;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * The servers screen (#42): a card for each saved server, with its pack, RAM, size and when
 * it last ran, and buttons to switch to it, change it, rename, duplicate or delete it.
 * <em>Add a server</em> stays at the bottom, outside the scrolling list.
 */
public final class ServersScreen extends Screen {

    private static final double COLUMN_WIDTH = 720;

    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;
    private final ThemeSwitcher themeSwitcher;
    private final ServersNavigation navigation;
    private final ServersService serversService;
    private final ServerRebuildFlow rebuildFlow;

    private final VBox cardColumn = new VBox(12);
    private final Label busyLabel = new Label();
    private final Button addButton = new Button("Add a server");

    /**
     * Where the screen's buttons lead.
     *
     * @param goBack       shows the server screen
     * @param addServer    shows the form for a new server
     * @param openSettings shows the form for the server with this ID
     * @param switchTo     shows the server screen and swaps to the server with this ID
     */
    public record ServersNavigation(
            Runnable goBack, Runnable addServer, Consumer<String> openSettings, Consumer<String> switchTo) {

        public ServersNavigation {
            Objects.requireNonNull(goBack, "goBack");
            Objects.requireNonNull(addServer, "addServer");
            Objects.requireNonNull(openSettings, "openSettings");
            Objects.requireNonNull(switchTo, "switchTo");
        }
    }

    /**
     * @param appPaths             the per-OS paths the servers live in
     * @param backgroundTaskRunner runs everything that touches files off the UI thread
     * @param errorReporter        where failures are reported
     * @param themeSwitcher        makes the moon/sun theme button in the header
     * @param navigation           where the buttons lead
     */
    public ServersScreen(
            final AppPathsService appPaths,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter,
            final ThemeSwitcher themeSwitcher,
            final ServersNavigation navigation) {
        super("Servers");
        this.backgroundTaskRunner = backgroundTaskRunner;
        this.errorReporter = errorReporter;
        this.themeSwitcher = themeSwitcher;
        this.navigation = navigation;
        final CommandRunner commandRunner = new ProcessCommandRunner();
        final ContainerRuntimeService runtimeService = new ContainerRuntimeService(commandRunner);
        final ProfileStoreService profileStore = new ProfileStoreService(appPaths);
        final Supplier<OperationResult<Boolean>> runningCheck = () -> runtimeService.detectRuntime()
                .flatMap(detection -> new ContainerCommandService(
                        commandRunner, detection.composeCommand(), appPaths.getDataDirectory().resolve("compose.yaml"))
                        .isContainerRunning());
        final WorldFolderService worldFolderService = WorldFolderService.createFor(commandRunner, runtimeService);
        final ModClassificationService modClassificationService =
                ModClassificationService.createForConfigDirectory(appPaths.getConfigDirectory());
        this.serversService = new ServersService(
                profileStore,
                new ServerDuplicationService(
                        profileStore,
                        new ProfilePackService(profileStore, new PackResolutionService(modClassificationService)),
                        worldFolderService,
                        runningCheck),
                new PackBuildService(profileStore, modClassificationService,
                        new ServerFilesBuildService(appPaths.getDataDirectory())),
                worldFolderService,
                runningCheck);
        this.rebuildFlow = new ServerRebuildFlow(
                ServerRebuildService.createFor(appPaths, worldFolderService, runningCheck),
                backgroundTaskRunner,
                errorReporter);
    }

    @Override
    protected Parent createRootNode() {
        final Button backButton = new Button("\u2039 Back");
        backButton.setCancelButton(true);
        backButton.setOnAction(ignoredEvent -> navigation.goBack().run());
        final Label titleLabel = new Label("Servers");
        titleLabel.getStyleClass().add("screen-title");
        final HBox headerRow = new HBox(12, backButton, titleLabel, createSpacer(), themeSwitcher.createToggleButton());
        headerRow.setAlignment(Pos.CENTER_LEFT);
        final Label subtitleLabel = new Label(
                "Each has its own world, pack and players. One runs at a time, always at the same address.");
        subtitleLabel.getStyleClass().add("screen-subtitle");
        subtitleLabel.setWrapText(true);

        final VBox column = new VBox(12, headerRow, subtitleLabel, cardColumn);
        column.setMaxWidth(COLUMN_WIDTH);
        final StackPane centeringPane = new StackPane(column);
        centeringPane.setAlignment(Pos.TOP_CENTER);
        centeringPane.getStyleClass().add("screen-root");
        final ScrollPane scrollPane = new ScrollPane(centeringPane);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("setup-scroll");

        addButton.getStyleClass().add("primary-button");
        addButton.setMinWidth(Region.USE_PREF_SIZE);
        addButton.setOnAction(ignoredEvent -> navigation.addServer().run());
        busyLabel.getStyleClass().add("field-note");
        busyLabel.setWrapText(true);
        final HBox footerColumn = new HBox(12, busyLabel, createSpacer(), addButton);
        footerColumn.setAlignment(Pos.CENTER_LEFT);
        footerColumn.setMaxWidth(COLUMN_WIDTH);
        final StackPane footerBar = new StackPane(footerColumn);
        footerBar.getStyleClass().add("setup-footer");

        final BorderPane screenPane = new BorderPane(scrollPane);
        screenPane.setBottom(footerBar);
        return screenPane;
    }

    @Override
    public void onScreenShown() {
        refreshServers();
    }

    private void refreshServers() {
        backgroundTaskRunner.runInBackground(serversService::listServers, listResult -> {
            if (listResult.isFailure()) {
                errorReporter.reportError(listResult.getError());
                return;
            }
            cardColumn.getChildren().setAll(listResult.getValue().stream().map(this::createServerCard).toList());
        });
    }

    private VBox createServerCard(final ServerSummary server) {
        final Label nameLabel = new Label(server.name());
        nameLabel.getStyleClass().add("server-name");
        final HBox topRow = new HBox(10, nameLabel);
        topRow.setAlignment(Pos.CENTER_LEFT);
        if (server.isActive()) {
            final Label stateLabel = new Label(server.isRunning() ? "running" : "active");
            stateLabel.getStyleClass().addAll("status-pill", server.isRunning() ? "status-running" : "status-stopped");
            stateLabel.setMinWidth(Region.USE_PREF_SIZE);
            topRow.getChildren().add(stateLabel);
        }
        topRow.getChildren().add(createSpacer());
        final VBox card = new VBox(topRow);
        card.getStyleClass().add("section-card");
        if (server.problem().isPresent()) {
            final Label problemLabel = new Label("\u26a0 " + server.problem().get());
            problemLabel.getStyleClass().add("check-problem");
            problemLabel.setWrapText(true);
            problemLabel.setMaxWidth(Double.MAX_VALUE);
            card.getChildren().add(problemLabel);
            return card;
        }
        if (!server.isActive()) {
            final Button switchButton = new Button("Switch to this server");
            switchButton.setMinWidth(Region.USE_PREF_SIZE);
            switchButton.setOnAction(ignoredEvent -> navigation.switchTo().accept(server.id()));
            topRow.getChildren().add(switchButton);
        }
        topRow.getChildren().add(createMoreMenu(server));
        final Label filesLabel = new Label(server.memoryLine());
        filesLabel.getStyleClass().add("field-note");
        card.getChildren().addAll(new Label(server.packLine()), filesLabel);
        backgroundTaskRunner.runInBackground(() -> serversService.describeFiles(server.id()), filesResult -> {
            if (filesResult.isSuccess()) {
                filesLabel.setText(server.memoryLine() + " \u00b7 " + filesResult.getValue());
            }
        });
        return card;
    }

    private MenuButton createMoreMenu(final ServerSummary server) {
        final MenuItem settingsItem = new MenuItem("Settings\u2026");
        settingsItem.setOnAction(ignoredEvent -> navigation.openSettings().accept(server.id()));
        final MenuItem renameItem = new MenuItem("Rename\u2026");
        renameItem.setOnAction(ignoredEvent -> askForNewName(server));
        final MenuItem duplicateItem = new MenuItem("Duplicate\u2026");
        duplicateItem.setOnAction(ignoredEvent -> askAboutCopy(server));
        final MenuItem deleteItem = new MenuItem(
                server.isActive() ? "Delete (switch to another server first)" : "Delete\u2026");
        deleteItem.setDisable(server.isActive());
        deleteItem.setOnAction(ignoredEvent -> askToDelete(server));
        final MenuButton moreButton = new MenuButton(
                "More", null, settingsItem, renameItem, duplicateItem, new SeparatorMenuItem(), deleteItem);
        if (server.hasBuiltFiles()) {
            final MenuItem rebuildItem = new MenuItem("Rebuild from your instance\u2026");
            rebuildItem.setOnAction(ignoredEvent -> rebuildFlow.startRebuild(
                    server.id(), getWindow(), this::setBusy, this::showRebuilt));
            moreButton.getItems().add(3, rebuildItem);
        }
        moreButton.setAccessibleText("More for " + server.name());
        moreButton.setMinWidth(Region.USE_PREF_SIZE);
        return moreButton;
    }

    private void askForNewName(final ServerSummary server) {
        final TextInputDialog nameDialog = new TextInputDialog(server.name());
        nameDialog.initOwner(getWindow());
        nameDialog.setTitle("Rename a server");
        nameDialog.setHeaderText("What do you call this server?");
        nameDialog.setGraphic(null);
        nameDialog.getEditor().setPrefWidth(380);
        nameDialog.showAndWait().ifPresent(newName -> runAction(
                "Renaming\u2026", () -> serversService.renameServer(server.id(), newName)));
    }

    private void askAboutCopy(final ServerSummary server) {
        backgroundTaskRunner.runInBackground(() -> serversService.readSize(server.id()), sizeResult -> {
            if (sizeResult.isFailure()) {
                errorReporter.reportError(sizeResult.getError());
                return;
            }
            new DuplicateServerDialog(
                    server.name(), serversService.suggestCopyName(server.name()), sizeResult.getValue(), getWindow())
                    .showAndWait()
                    .ifPresent(answer -> runAction(
                            answer.includesWorld() ? "Copying the world\u2026" : "Adding the copy\u2026",
                            () -> serversService.duplicateServer(server.id(), answer.name(), answer.includesWorld())));
        });
    }

    private void askToDelete(final ServerSummary server) {
        backgroundTaskRunner.runInBackground(() -> serversService.readSize(server.id()), sizeResult -> {
            if (sizeResult.isFailure()) {
                errorReporter.reportError(sizeResult.getError());
                return;
            }
            if (confirmDeletion(server.name(), sizeResult.getValue())) {
                runAction("Deleting\u2026", () -> serversService.deleteServer(server.id()));
            }
        });
    }

    private boolean confirmDeletion(final String serverName, final Optional<String> worldSize) {
        final Alert deleteDialog = new Alert(Alert.AlertType.CONFIRMATION);
        deleteDialog.initOwner(getWindow());
        deleteDialog.setTitle("Delete a server");
        deleteDialog.setHeaderText("Delete " + serverName + worldSize
                .map(size -> " and its world (" + size + ")?")
                .orElse("?"));
        deleteDialog.setContentText("This can't be undone. Your other servers and your CurseForge instances stay.");
        final ButtonType deleteButtonType = new ButtonType("Delete", ButtonBar.ButtonData.OTHER);
        deleteDialog.getButtonTypes().setAll(deleteButtonType, ButtonType.CANCEL);
        // Enter must never delete a world.
        final Button cancelButton = (Button) deleteDialog.getDialogPane().lookupButton(ButtonType.CANCEL);
        cancelButton.setDefaultButton(true);
        deleteDialog.setOnShown(ignoredEvent -> cancelButton.requestFocus());
        return deleteDialog.showAndWait().filter(answer -> answer == deleteButtonType).isPresent();
    }

    private void showRebuilt(final String rebuiltText) {
        refreshServers();
        busyLabel.setText(rebuiltText);
    }

    /** One change at a time, with the cards locked until it is done. */
    private void runAction(final String busyText, final Supplier<? extends OperationResult<?>> action) {
        setBusy(busyText);
        backgroundTaskRunner.runInBackground(() -> action.get().map(ignoredValue -> true), actionResult -> {
            setBusy("");
            if (actionResult.isFailure()) {
                errorReporter.reportError(actionResult.getError());
            }
            refreshServers();
        });
    }

    private void setBusy(final String busyText) {
        busyLabel.setText(busyText);
        cardColumn.setDisable(!busyText.isEmpty());
        addButton.setDisable(!busyText.isEmpty());
    }

    private Window getWindow() {
        return cardColumn.getScene().getWindow();
    }

    private static Region createSpacer() {
        final Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }
}
