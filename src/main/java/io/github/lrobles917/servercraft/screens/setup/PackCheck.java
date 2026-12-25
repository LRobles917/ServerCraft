package io.github.lrobles917.servercraft.screens.setup;

import java.util.Objects;

import io.github.lrobles917.servercraft.pack.PackDefinition;

/**
 * What the setup screen shows about a pack before anything is saved.
 *
 * @param definition the pack a save would store, for its world types and its name
 * @param summary    one line naming the pack, the added mods the server gets and the ones
 *                   saving will ask about
 */
public record PackCheck(PackDefinition definition, String summary) {

    public PackCheck {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(summary, "summary");
    }
}
