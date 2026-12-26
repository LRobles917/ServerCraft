package io.github.lrobles917.servercraft.profile;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.ResolvedPack;

/**
 * How a CurseForge instance differs from the pack its server was set up with (#41). The
 * server keeps what was chosen until the owner applies the change.
 *
 * @param otherPack    the name and version of the pack the instance has now, when that is
 *                     another version or another pack; empty when only the added mods differ
 * @param unsortedMods added mods ServerCraft doesn't know the side of yet
 * @param addedMods    mods the server would get
 * @param updatedMods  mods the server has in another version
 * @param removedMods  mods the server would lose
 * @param changedPack  what the server would run after applying it; empty with another pack,
 *                     and when the server files are built here
 * @param needsRebuild true when the server files are built here, so the change takes a
 *                     rebuild (#43)
 */
public record InstanceChange(
        Optional<String> otherPack,
        List<ModReference> unsortedMods,
        List<ModReference> addedMods,
        List<ModReference> updatedMods,
        List<ModReference> removedMods,
        Optional<ResolvedPack> changedPack,
        boolean needsRebuild) {

    /** The most mods named one by one, so the message stays short. */
    private static final int MOST_NAMED_MODS = 3;

    public InstanceChange {
        Objects.requireNonNull(otherPack, "otherPack");
        unsortedMods = List.copyOf(unsortedMods);
        addedMods = List.copyOf(addedMods);
        updatedMods = List.copyOf(updatedMods);
        removedMods = List.copyOf(removedMods);
        Objects.requireNonNull(changedPack, "changedPack");
    }

    /**
     * @return true when it is only about added mods, which a restart puts on the server.
     *         Another version of the pack needs a backup first (#7)
     */
    public boolean canApply() {
        return changedPack.isPresent();
    }

    /**
     * @param storedPack the pack the server runs
     * @return the change in a sentence or two, ready to show
     */
    public String describe(final ResolvedPack storedPack) {
        if (otherPack.isPresent()) {
            final PackDefinition stored = storedPack.definition();
            return "Your CurseForge instance is now " + otherPack.get()
                    + ". This server stays on " + (stored.packName() + " " + stored.packVersion()).trim()
                    + ", so players need that version to join.";
        }
        return "Mods changed in your CurseForge instance: " + String.join("; ", Stream.of(
                describeMods("new ", addedMods),
                describeMods("updated ", updatedMods),
                describeMods("removed ", removedMods),
                describeMods("new, for you to sort: ", unsortedMods))
                .flatMap(Optional::stream)
                .toList()) + ".";
    }

    private static Optional<String> describeMods(final String prefix, final List<ModReference> mods) {
        if (mods.isEmpty()) {
            return Optional.empty();
        }
        final String names = String.join(", ", mods.stream()
                .limit(MOST_NAMED_MODS)
                .map(ModReference::displayName)
                .toList());
        final int unnamedCount = mods.size() - MOST_NAMED_MODS;
        return Optional.of(prefix + names + (unnamedCount > 0 ? " and " + unnamedCount + " more" : ""));
    }
}
