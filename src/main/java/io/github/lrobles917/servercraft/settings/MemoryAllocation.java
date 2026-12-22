package io.github.lrobles917.servercraft.settings;

import java.util.Objects;

/**
 * How much heap the server gets, and where that number came from — the owner sees both
 * in the window (#5, #10).
 *
 * @param gigabytes the heap size, in whole GB
 * @param reason    plain-language provenance, e.g. "suggested from 11.2 GB free"
 * @param source    which rule chose it, e.g. {@link MemorySource#SUGGESTED}
 */
public record MemoryAllocation(int gigabytes, String reason, MemorySource source) {

    public MemoryAllocation {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(source, "source");
    }
}
