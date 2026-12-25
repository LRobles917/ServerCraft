package io.github.lrobles917.servercraft.core;

import java.util.Locale;

/**
 * Writes file sizes the same way everywhere.
 */
public final class SizeText {

    /**
     * @param sizeBytes a number of bytes
     * @return it in decimal units, like the rest of the app, e.g. "2.3 GB" or "297 MB"
     */
    public static String format(final long sizeBytes) {
        return sizeBytes >= 1_000_000_000L
                ? String.format(Locale.ROOT, "%.1f GB", sizeBytes / 1_000_000_000.0)
                : Math.max(1, Math.round(sizeBytes / 1_000_000.0)) + " MB";
    }

    private SizeText() {
        throw new AssertionError("not instantiable");
    }
}
