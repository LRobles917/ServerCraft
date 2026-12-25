package io.github.lrobles917.servercraft.screens.setup;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * One line of the setup screen's pack list.
 *
 * @param instanceDirectory the CurseForge instance the pack comes from, or empty for the
 *                          pack built into ServerCraft
 * @param label             what the list shows
 */
public record PackChoice(Optional<Path> instanceDirectory, String label) {

    public PackChoice {
        Objects.requireNonNull(instanceDirectory, "instanceDirectory");
        Objects.requireNonNull(label, "label");
    }
}
