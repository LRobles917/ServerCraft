package io.github.lrobles917.servercraft.headless;

import java.util.List;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Turns the arguments after {@code --headless} into a {@link HeadlessCommand}, or a
 * usage error. Never throws.
 */
public final class HeadlessCommandParser {

    static final String USAGE = "usage: servercraft --headless <up|down|status|logs|backup>";

    /**
     * @param arguments everything after the {@code --headless} flag
     * @return the command, or a usage error shown to the caller
     */
    public OperationResult<HeadlessCommand> parse(final List<String> arguments) {
        if (arguments.size() != 1) {
            return OperationResult.failure(usageError(
                    "servercraft --headless needs exactly one command."));
        }
        final String commandName = arguments.getFirst();
        for (final HeadlessCommand command : HeadlessCommand.values()) {
            if (command.getCommandLineName().equals(commandName)) {
                return OperationResult.success(command);
            }
        }
        return OperationResult.failure(usageError(
                "unknown command '" + commandName + "'."));
    }

    private static UserFacingError usageError(final String message) {
        return new UserFacingError(
                "Headless command not understood",
                message,
                "",
                USAGE);
    }
}
