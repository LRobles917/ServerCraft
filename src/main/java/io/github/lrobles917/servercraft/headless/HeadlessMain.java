package io.github.lrobles917.servercraft.headless;

import java.io.PrintStream;
import java.util.List;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.server.ServerStatus;
import io.github.lrobles917.servercraft.server.ServerStatusService;

/**
 * The headless entry point: drives the same Services as the window, without JavaFX, for
 * {@code servercraft --headless up|down|status|logs|backup}. Scaffold from #2: {@code status}
 * answers through {@link ServerStatusService}; the lifecycle commands print what arrives
 * with #5, so a caller on boot (#8) sees a clear message instead of silence.
 */
public final class HeadlessMain {

    /**
     * Run without a window.
     *
     * @param arguments everything after the {@code --headless} flag
     * @param appPaths  the per-OS paths, injected for tests
     * @param output    where the answer is printed, normally {@code System.out}
     * @return the process exit code: 0 success, 1 the command failed, 2 bad usage
     */
    public static int run(
            final List<String> arguments,
            final AppPathsService appPaths,
            final PrintStream output) {
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(appPaths, "appPaths");
        Objects.requireNonNull(output, "output");
        final OperationResult<HeadlessCommand> parseResult = new HeadlessCommandParser().parse(arguments);
        if (parseResult.isFailure()) {
            printError(output, parseResult.getError());
            return 2;
        }
        return switch (parseResult.getValue()) {
            case STATUS -> runStatus(appPaths, output);
            case UP, DOWN, LOGS, BACKUP -> runNotAvailableYet(parseResult.getValue(), output);
        };
    }

    private static int runStatus(final AppPathsService appPaths, final PrintStream output) {
        final OperationResult<ServerStatus> statusResult = new ServerStatusService(appPaths).getServerStatus();
        if (statusResult.isFailure()) {
            printError(output, statusResult.getError());
            return 1;
        }
        output.println("status: " + statusResult.getValue().summary());
        return 0;
    }

    private static int runNotAvailableYet(final HeadlessCommand command, final PrintStream output) {
        output.println(command.getCommandLineName() + ": not available yet"
                + " - the server lifecycle arrives with #5; the scaffold answers 'status'.");
        return 0;
    }

    private static void printError(final PrintStream output, final UserFacingError error) {
        output.println("servercraft: " + error.getErrorMessage()
                + (error.getSuggestedAction().isEmpty() ? "" : " " + error.getSuggestedAction()));
    }

    private HeadlessMain() {
        // A namespace of static entry logic; nothing to construct.
        throw new AssertionError("not instantiable");
    }
}
