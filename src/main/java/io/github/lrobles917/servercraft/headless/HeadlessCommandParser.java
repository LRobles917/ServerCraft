package io.github.lrobles917.servercraft.headless;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;

/**
 * Turns the arguments after {@code --headless} into a {@link HeadlessInvocation}, or a
 * usage error. {@code up} also takes {@code --memory <n>G} (or {@code --memory=<n>G}).
 * Never throws.
 */
public final class HeadlessCommandParser {

    static final String USAGE = "usage: servercraft --headless <up|down|status|logs|backup|update>"
            + "  (up also takes --memory <n>G)";

    private static final String MEMORY_FLAG = "--memory";

    /**
     * @param arguments everything after the {@code --headless} flag
     * @return the invocation, or a usage error shown to the caller
     */
    public OperationResult<HeadlessInvocation> parse(final List<String> arguments) {
        final List<String> commandWords = new ArrayList<>();
        Optional<String> memoryText = Optional.empty();
        for (int index = 0; index < arguments.size(); index++) {
            final String argument = arguments.get(index);
            if (argument.equals(MEMORY_FLAG)) {
                if (index + 1 >= arguments.size()) {
                    return OperationResult.failure(usageError("--memory needs an amount, e.g. --memory 10G."));
                }
                memoryText = Optional.of(arguments.get(++index));
            } else if (argument.startsWith(MEMORY_FLAG + "=")) {
                memoryText = Optional.of(argument.substring(MEMORY_FLAG.length() + 1));
            } else {
                commandWords.add(argument);
            }
        }
        if (commandWords.size() != 1) {
            return OperationResult.failure(usageError(
                    "servercraft --headless needs exactly one command."));
        }
        final String commandName = commandWords.getFirst();
        final Optional<HeadlessCommand> command = findCommand(commandName);
        if (command.isEmpty()) {
            return OperationResult.failure(usageError("unknown command '" + commandName + "'."));
        }
        if (memoryText.isEmpty()) {
            return OperationResult.success(new HeadlessInvocation(command.get(), OptionalInt.empty()));
        }
        if (command.get() != HeadlessCommand.UP) {
            return OperationResult.failure(usageError("--memory only applies to up."));
        }
        final OptionalInt memoryGigabytes = MemoryAllocationService.parseGigabytes(memoryText.get());
        if (memoryGigabytes.isEmpty()) {
            return OperationResult.failure(usageError("--memory '" + memoryText.get()
                    + "' is not an amount from 1G to " + MemoryAllocationService.LARGEST_ALLOWED_GIGABYTES + "G."));
        }
        return OperationResult.success(new HeadlessInvocation(command.get(), memoryGigabytes));
    }

    private static Optional<HeadlessCommand> findCommand(final String commandName) {
        for (final HeadlessCommand command : HeadlessCommand.values()) {
            if (command.getCommandLineName().equals(commandName)) {
                return Optional.of(command);
            }
        }
        return Optional.empty();
    }

    private static UserFacingError usageError(final String message) {
        return new UserFacingError(
                "Headless command not understood",
                message,
                "",
                USAGE);
    }
}
