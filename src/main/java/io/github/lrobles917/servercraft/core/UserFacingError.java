package io.github.lrobles917.servercraft.core;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Objects;

/**
 * A problem described for the user: what went wrong in plain language, what to do about
 * it, and the technical detail for the log and the "details" section of the error dialog.
 */
public final class UserFacingError {

    private final String errorTitle;
    private final String errorMessage;
    private final String technicalDetail;
    private final String suggestedAction;

    /**
     * @param errorTitle      short headline, e.g. "Server did not start"
     * @param errorMessage    one or two plain-language sentences about what happened
     * @param technicalDetail command output, stack trace or path; may be empty
     * @param suggestedAction what the user can do next
     */
    public UserFacingError(
            final String errorTitle,
            final String errorMessage,
            final String technicalDetail,
            final String suggestedAction) {
        this.errorTitle = Objects.requireNonNull(errorTitle, "errorTitle");
        this.errorMessage = Objects.requireNonNull(errorMessage, "errorMessage");
        this.technicalDetail = Objects.requireNonNull(technicalDetail, "technicalDetail");
        this.suggestedAction = Objects.requireNonNull(suggestedAction, "suggestedAction");
    }

    /**
     * Describes an exception nobody expected, so the launcher can show it and keep running.
     *
     * @param unexpectedThrowable the exception or error that escaped
     * @return an error whose technical detail is the full stack trace
     */
    public static UserFacingError fromUnexpectedThrowable(final Throwable unexpectedThrowable) {
        final StringWriter stackTraceWriter = new StringWriter();
        unexpectedThrowable.printStackTrace(new PrintWriter(stackTraceWriter));
        return new UserFacingError(
                "Something went wrong",
                "ServerCraft hit an unexpected problem. It is still running.",
                stackTraceWriter.toString(),
                "Try again. If it keeps happening, read servercraft.log in the log folder.");
    }

    public String getErrorTitle() {
        return errorTitle;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getTechnicalDetail() {
        return technicalDetail;
    }

    public String getSuggestedAction() {
        return suggestedAction;
    }

    @Override
    public String toString() {
        return errorTitle + ": " + errorMessage;
    }
}
