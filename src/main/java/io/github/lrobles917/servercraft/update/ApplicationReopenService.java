package io.github.lrobles917.servercraft.update;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Opens ServerCraft again after a Linux update. The shell that does it is started
 * <em>before</em> the update and waits: afterwards, Java's own helper for starting
 * processes may already belong to a newer Java and refuse to work for this one. If
 * ServerCraft closes without asking, the shell ends without opening anything.
 */
public final class ApplicationReopenService implements Service {

    private static final String WAITING_SHELL_SCRIPT =
            "read -r answer && [ \"$answer\" = reopen ] && exec \"$0\"";

    private final Optional<Path> packagedAppPath;
    private final ProcessStarter processStarter;
    private Optional<Process> waitingShell = Optional.empty();

    /**
     * @param packagedAppPath the installed app's binary, or empty for a source checkout
     * @param processStarter  starts the waiting shell
     */
    public ApplicationReopenService(final Optional<Path> packagedAppPath, final ProcessStarter processStarter) {
        this.packagedAppPath = Objects.requireNonNull(packagedAppPath, "packagedAppPath");
        this.processStarter = Objects.requireNonNull(processStarter, "processStarter");
    }

    /**
     * Gets ready to reopen; call it before installing. A failure only means that the user
     * opens ServerCraft themselves, so it is reported by {@link #reopenApplication()}.
     */
    public synchronized void prepareToReopen() {
        if (packagedAppPath.isEmpty() || waitingShell.filter(Process::isAlive).isPresent()) {
            return;
        }
        final ProcessBuilder shellBuilder = new ProcessBuilder(
                "/bin/sh", "-c", WAITING_SHELL_SCRIPT, packagedAppPath.get().toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        // The packaged app's launcher marks its environment; a new launcher must not see that.
        shellBuilder.environment().keySet().removeIf(variableName -> variableName.startsWith("_JPACKAGE"));
        try {
            waitingShell = Optional.of(processStarter.startProcess(shellBuilder));
        } catch (final IOException | SecurityException startException) {
            waitingShell = Optional.empty();
        }
    }

    /**
     * Opens a new ServerCraft; the caller closes this one right after.
     *
     * @return success, or a readable error; never throws
     */
    public synchronized OperationResult<Void> reopenApplication() {
        if (waitingShell.filter(Process::isAlive).isEmpty()) {
            return OperationResult.failure(reopenError("the waiting shell is not running"));
        }
        try (OutputStream shellInput = waitingShell.get().getOutputStream()) {
            shellInput.write("reopen\n".getBytes(StandardCharsets.US_ASCII));
            return OperationResult.success(null);
        } catch (final IOException writeException) {
            return OperationResult.failure(reopenError(writeException.toString()));
        }
    }

    private static UserFacingError reopenError(final String technicalDetail) {
        return new UserFacingError(
                "ServerCraft could not reopen itself",
                "The update is installed, but ServerCraft could not open the new version.",
                technicalDetail,
                "Close ServerCraft, then open it again.");
    }
}
