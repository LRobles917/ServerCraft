package io.github.lrobles917.servercraft.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * Appends errors to the launcher log so they can be read after the dialog is closed. The
 * log file lives in the per-OS log directory from {@code AppPathsService}. Writing the
 * log never throws: a log that can't be written must not cause a second error.
 */
public final class ErrorLogWriter {

    /**
     * The log is rotated to {@code servercraft.log.1} once it grows past this size.
     */
    static final long MAXIMUM_LOG_FILE_BYTES = 1024L * 1024L;

    private final Path logFile;

    /**
     * @param logFile the file errors are appended to, e.g. {@code AppPathsService#getLogFile()}
     */
    public ErrorLogWriter(final Path logFile) {
        this.logFile = Objects.requireNonNull(logFile, "logFile");
    }

    public Path getLogFile() {
        return logFile;
    }

    /**
     * @return true if the error was written, false if the log could not be written
     */
    public synchronized boolean writeError(final UserFacingError error) {
        final String logEntry = "=== " + OffsetDateTime.now() + " " + error.getErrorTitle() + "\n"
                + error.getErrorMessage() + "\n"
                + "Suggested action: " + error.getSuggestedAction() + "\n"
                + (error.getTechnicalDetail().isEmpty() ? "" : error.getTechnicalDetail().stripTrailing() + "\n")
                + "\n";
        try {
            Files.createDirectories(logFile.toAbsolutePath().getParent());
            rotateLogFileIfTooLarge();
            Files.writeString(logFile, logEntry, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.WRITE);
            return true;
        } catch (final IOException | SecurityException writeException) {
            return false;
        }
    }

    private void rotateLogFileIfTooLarge() throws IOException {
        if (Files.isRegularFile(logFile) && Files.size(logFile) > MAXIMUM_LOG_FILE_BYTES) {
            final Path rotatedLogFile = logFile.resolveSibling(logFile.getFileName() + ".1");
            Files.move(logFile, rotatedLogFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
