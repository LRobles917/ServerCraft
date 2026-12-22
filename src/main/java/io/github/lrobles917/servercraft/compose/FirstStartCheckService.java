package io.github.lrobles917.servercraft.compose;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * The check the launcher runs after the server's first start (#5 wires it into the
 * window and the headless report, and reports it if it fails): the pack's CraftTweaker
 * scripts must have been unpacked into the data folder, and CraftTweaker must have
 * finished loading them. A friend's machine has no client scripts to compare with, so
 * the server itself is the witness: {@code scripts/} holds files, and
 * {@code logs/crafttweaker.log} records the completed run (42 scripts for 4.0.3).
 */
public final class FirstStartCheckService implements Service {

    /**
     * The line CraftTweaker writes when every script loaded.
     */
    static final String CRAFTTWEAKER_SUCCESS_LINE =
            "Execution for loader 'crafttweaker' completed successfully";

    private final Path serverDataDirectory;

    /**
     * @param serverDataDirectory the directory the container mounts as {@code /data}
     */
    public FirstStartCheckService(final Path serverDataDirectory) {
        this.serverDataDirectory = Objects.requireNonNull(serverDataDirectory, "serverDataDirectory");
    }

    /**
     * @return the check's outcome, or a readable error saying what is missing; never
     *         throws
     */
    public OperationResult<FirstStartCheck> checkFirstStart() {
        final Path scriptsDirectory = serverDataDirectory.resolve("scripts");
        final int scriptCount = countScriptFiles(scriptsDirectory);
        if (scriptCount == 0) {
            return OperationResult.failure(new UserFacingError(
                    "The pack's scripts are missing",
                    "The server's data folder has no CraftTweaker scripts, so recipes would not match the clients'.",
                    scriptsDirectory.toString(),
                    "Delete the data folder and let the server generate it again; if it repeats,"
                            + " the server-files zip in the cache may be corrupt (it is checked on download)."));
        }
        final Path craftTweakerLog = serverDataDirectory.resolve("logs").resolve("crafttweaker.log");
        if (!Files.isRegularFile(craftTweakerLog)) {
            return OperationResult.failure(new UserFacingError(
                    "CraftTweaker log is missing",
                    "The server has not written its CraftTweaker log, so the scripts' loading cannot be confirmed.",
                    craftTweakerLog.toString(),
                    "Wait until the first start finishes, then check again."));
        }
        final String logText;
        try {
            logText = Files.readString(craftTweakerLog, StandardCharsets.UTF_8);
        } catch (final IOException | SecurityException readException) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(readException));
        }
        if (!logText.contains(CRAFTTWEAKER_SUCCESS_LINE)) {
            return OperationResult.failure(new UserFacingError(
                    "CraftTweaker did not finish",
                    "The CraftTweaker log does not end with its completed-successfully line,"
                            + " so one or more scripts may have failed to load.",
                    craftTweakerLog.toString(),
                    "Open the log and read the errors above the end; a pack update usually fixes them."));
        }
        return OperationResult.success(new FirstStartCheck(
                scriptCount,
                scriptCount + " scripts unpacked and loaded by CraftTweaker"));
    }

    private int countScriptFiles(final Path scriptsDirectory) {
        if (!Files.isDirectory(scriptsDirectory)) {
            return 0;
        }
        try (Stream<Path> scriptPaths = Files.walk(scriptsDirectory)) {
            return (int) scriptPaths.filter(Files::isRegularFile).count();
        } catch (final IOException | SecurityException countException) {
            return 0;
        }
    }
}
