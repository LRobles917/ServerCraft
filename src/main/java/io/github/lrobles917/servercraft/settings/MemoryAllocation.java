package io.github.lrobles917.servercraft.settings;

/**
 * How much heap the server gets, and where that number came from — the owner sees both
 * in the window (#5).
 *
 * @param gigabytes the heap size, in whole GB
 * @param reason    plain-language provenance, e.g. "suggested from 11.2 GB free"
 */
public record MemoryAllocation(int gigabytes, String reason) {
}
