package io.github.lrobles917.servercraft.pack;

import java.util.Objects;

/**
 * Where a mod probably belongs, for the owner to confirm or change (#43).
 *
 * @param mod    the mod
 * @param side   the suggested side
 * @param reason why
 */
public record SideSuggestion(ModReference mod, ModSide side, SideReason reason) {

    public SideSuggestion {
        Objects.requireNonNull(mod, "mod");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(reason, "reason");
    }

    /**
     * @return true when the server gets the mod
     */
    public boolean isForServer() {
        return side.isOnServer();
    }
}
