package io.github.lrobles917.servercraft.pack;

/**
 * One mod with the side it must be on.
 *
 * @param mod  the mod, by its numeric IDs
 * @param side the side the mod-sides list gives it
 */
public record ClassifiedMod(ModReference mod, ModSide side) {
}
