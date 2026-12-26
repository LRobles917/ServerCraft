package io.github.lrobles917.servercraft.ui;

import java.util.Objects;
import java.util.function.Consumer;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.SizeText;
import io.github.lrobles917.servercraft.serverfiles.RebuildPlan;
import io.github.lrobles917.servercraft.serverfiles.ServerRebuildService;
import javafx.stage.Window;

/**
 * Builds a server's files again from its instance (#43): reads the instance, shows the
 * mods, then builds. The server screen and the servers screen both start it.
 */
public final class ServerRebuildFlow {

    private final ServerRebuildService rebuildService;
    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;

    /**
     * @param rebuildService       does the work
     * @param backgroundTaskRunner runs it off the UI thread
     * @param errorReporter        where a failure is reported
     */
    public ServerRebuildFlow(
            final ServerRebuildService rebuildService,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter) {
        this.rebuildService = Objects.requireNonNull(rebuildService, "rebuildService");
        this.backgroundTaskRunner = Objects.requireNonNull(backgroundTaskRunner, "backgroundTaskRunner");
        this.errorReporter = Objects.requireNonNull(errorReporter, "errorReporter");
    }

    /**
     * @param serverId     the server's folder name
     * @param ownerWindow  the window the dialog belongs to
     * @param busyReporter told what is happening, and an empty text once it is over
     * @param onRebuilt    receives one line about the new server files; not called when the
     *                     owner cancels or something fails
     */
    public void startRebuild(
            final String serverId,
            final Window ownerWindow,
            final Consumer<String> busyReporter,
            final Consumer<String> onRebuilt) {
        busyReporter.accept("Reading your instance\u2026");
        backgroundTaskRunner.runInBackground(() -> rebuildService.prepareRebuild(serverId), planResult -> {
            busyReporter.accept("");
            if (planResult.isFailure()) {
                errorReporter.reportError(planResult.getError());
                return;
            }
            final RebuildPlan plan = planResult.getValue();
            new ModReviewDialog(plan.review(), "Rebuild the server files",
                    plan.worldBytes().map(SizeText::format), ownerWindow)
                    .showAndWait()
                    .ifPresent(answer -> buildAgain(plan, answer, busyReporter, onRebuilt));
        });
    }

    private void buildAgain(
            final RebuildPlan plan,
            final ModReviewDialog.Answer answer,
            final Consumer<String> busyReporter,
            final Consumer<String> onRebuilt) {
        busyReporter.accept("Building the server files\u2026");
        backgroundTaskRunner.runInBackground(
                () -> rebuildService.rebuildServer(plan, answer.sidesByProjectId(), answer.keepsCopy()),
                rebuildResult -> {
                    busyReporter.accept("");
                    if (rebuildResult.isFailure()) {
                        errorReporter.reportError(rebuildResult.getError());
                        return;
                    }
                    onRebuilt.accept(rebuildResult.getValue());
                });
    }
}
