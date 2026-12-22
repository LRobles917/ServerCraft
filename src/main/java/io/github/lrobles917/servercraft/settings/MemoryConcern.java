package io.github.lrobles917.servercraft.settings;

import java.util.Objects;

/**
 * Something the owner should know about a heap size before Start: it may not fit in
 * the free RAM, or it is small enough that the pack is likely to lag. A concern warns
 * and asks for confirmation; it never blocks.
 *
 * @param message what is wrong, e.g. "14 GB of RAM may not fit: only about 9 GB is free."
 * @param hint    what the owner can do about it
 */
public record MemoryConcern(String message, String hint) {

    public MemoryConcern {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(hint, "hint");
    }
}
