package io.github.lrobles917.servercraft.headless;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * One parsed headless command line: the command, and for {@code up} the optional
 * {@code --memory <n>G} amount, which wins over every other memory source (#10).
 *
 * @param command             the command to run
 * @param memoryFlagGigabytes the {@code --memory} amount, empty when not given
 */
public record HeadlessInvocation(HeadlessCommand command, OptionalInt memoryFlagGigabytes) {

    public HeadlessInvocation {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(memoryFlagGigabytes, "memoryFlagGigabytes");
    }
}
