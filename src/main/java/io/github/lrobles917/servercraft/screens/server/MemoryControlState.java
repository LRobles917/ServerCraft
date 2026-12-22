package io.github.lrobles917.servercraft.screens.server;

import java.util.List;
import java.util.Objects;

import io.github.lrobles917.servercraft.settings.MemorySource;

/**
 * What the server screen's RAM control shows: the amount Start would use right now,
 * where it came from in words, which rule chose it, and any concerns about it.
 *
 * @param gigabytes       the heap Start would use
 * @param reasonText      where it came from, ready to show, e.g. "Suggested from 11.2 GB free"
 * @param source          which rule chose it
 * @param concernMessages warnings about this amount on this machine now; empty when fine
 */
public record MemoryControlState(
        int gigabytes, String reasonText, MemorySource source, List<String> concernMessages) {

    public MemoryControlState {
        Objects.requireNonNull(reasonText, "reasonText");
        Objects.requireNonNull(source, "source");
        concernMessages = List.copyOf(concernMessages);
    }

    /**
     * @return true when the owner picked the amount, so "Use suggested" can undo it
     */
    public boolean isChosenByOwner() {
        return source == MemorySource.SETTINGS;
    }

    /**
     * @return true when {@code SERVERCRAFT_MEMORY} decides, so the window cannot change it
     */
    public boolean isLockedByEnvironment() {
        return source == MemorySource.ENVIRONMENT;
    }
}
