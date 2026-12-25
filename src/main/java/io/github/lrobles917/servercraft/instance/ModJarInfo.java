package io.github.lrobles917.servercraft.instance;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import io.github.lrobles917.servercraft.pack.ModSide;

/**
 * What a mod's jar says about itself.
 *
 * @param names the names a mod loader's error could use for it, in lower case: its mod IDs
 *              and Java module name
 * @param side  {@link ModSide#CLIENT} or {@link ModSide#SERVER} when it says it is only for
 *              that side; empty when it says nothing or works on both
 */
public record ModJarInfo(Set<String> names, Optional<ModSide> side) {

    /** A jar that says nothing. */
    static final ModJarInfo NOTHING_KNOWN = new ModJarInfo(Set.of(), Optional.empty());

    public ModJarInfo {
        names = Set.copyOf(names);
        Objects.requireNonNull(side, "side");
    }
}
