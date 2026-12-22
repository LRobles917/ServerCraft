package io.github.lrobles917.servercraft.core;

import java.util.Objects;
import java.util.concurrent.Executor;

import javafx.scene.control.Alert;
import javafx.scene.control.TextArea;
import javafx.stage.Window;

/**
 * Turns any error into a log entry plus, while the window is up, an error dialog, so
 * nothing unexpected becomes a dead window. Installed once at startup as the default
 * uncaught-exception handler.
 */
public final class ErrorReporter {

    private final ErrorLogWriter errorLogWriter;
    private final Executor uiThreadExecutor;
    private Window ownerWindow;

    /**
     * @param errorLogWriter   where errors are appended for later reading
     * @param uiThreadExecutor runs dialogs on the UI thread ({@code Platform::runLater} in the app)
     */
    public ErrorReporter(final ErrorLogWriter errorLogWriter, final Executor uiThreadExecutor) {
        this.errorLogWriter = Objects.requireNonNull(errorLogWriter, "errorLogWriter");
        this.uiThreadExecutor = Objects.requireNonNull(uiThreadExecutor, "uiThreadExecutor");
    }

    public ErrorLogWriter getErrorLogWriter() {
        return errorLogWriter;
    }

    /**
     * @param ownerWindow the window the error dialogs belong to; set as soon as it exists
     */
    public void setOwnerWindow(final Window ownerWindow) {
        this.ownerWindow = ownerWindow;
    }

    /**
     * Makes any uncaught exception on any thread an error dialog plus a log entry.
     */
    public void installAsDefaultUncaughtExceptionHandler() {
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) ->
                reportError(UserFacingError.fromUnexpectedThrowable(throwable)));
    }

    /**
     * Logs the error and shows it as a dialog on the UI thread. Never throws.
     */
    public void reportError(final UserFacingError error) {
        Objects.requireNonNull(error, "error");
        errorLogWriter.writeError(error);
        uiThreadExecutor.execute(() -> showErrorDialog(error));
    }

    private void showErrorDialog(final UserFacingError error) {
        final Alert errorAlert = new Alert(Alert.AlertType.ERROR);
        if (ownerWindow != null) {
            errorAlert.initOwner(ownerWindow);
        }
        errorAlert.setTitle(error.getErrorTitle());
        errorAlert.setHeaderText(error.getErrorMessage());
        errorAlert.setContentText(error.getSuggestedAction());
        if (!error.getTechnicalDetail().isBlank()) {
            final TextArea detailArea = new TextArea(error.getTechnicalDetail());
            detailArea.setEditable(false);
            detailArea.setWrapText(true);
            detailArea.setMaxHeight(200);
            errorAlert.getDialogPane().setExpandableContent(detailArea);
        }
        errorAlert.showAndWait();
    }
}
