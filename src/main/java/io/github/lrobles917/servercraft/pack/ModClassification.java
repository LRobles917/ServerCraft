package io.github.lrobles917.servercraft.pack;

import java.util.List;

/**
 * The outcome of classifying the mods added on top of the pack: the known ones with
 * their sides, and the ones nobody has classified yet. An unknown mod is never guessed —
 * it is reported so the owner can be asked.
 *
 * @param knownMods  the classified mods, in the order they were given
 * @param unknownMods the mods no side list mentions
 */
public record ModClassification(List<ClassifiedMod> knownMods, List<ModReference> unknownMods) {

    public ModClassification {
        knownMods = List.copyOf(knownMods);
        unknownMods = List.copyOf(unknownMods);
    }

    /**
     * @param side the side to select
     * @return the mods classified with that side, in the order they were given
     */
    public List<ModReference> getModsForSide(final ModSide side) {
        return knownMods.stream()
                .filter(classifiedMod -> classifiedMod.side() == side)
                .map(ClassifiedMod::mod)
                .toList();
    }
}
