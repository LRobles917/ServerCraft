package io.github.lrobles917.servercraft.headless;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * One parsed headless command line: the command, and for {@code up} the optional
 * {@code --memory <n>G} amount, which wins over every other memory source (#10), and the
 * optional {@code --profile <name>}, the saved server to switch to first (#39).
 *
 * @param command             the command to run
 * @param memoryFlagGigabytes the {@code --memory} amount, empty when not given
 * @param profileName         the {@code --profile} server, empty for the active one
 */
public record HeadlessInvocation(
        HeadlessCommand command, OptionalInt memoryFlagGigabytes, Optional<String> profileName) {

    public HeadlessInvocation {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(memoryFlagGigabytes, "memoryFlagGigabytes");
        Objects.requireNonNull(profileName, "profileName");
    }
}
