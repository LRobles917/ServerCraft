package io.github.lrobles917.servercraft.pack;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The pack as it applies to one machine's server: its definition, the mods the server
 * runs, and the added mods nobody has sorted yet, which the owner is asked about.
 *
 * <p>With the author's server files, {@code serverMods} are the mods installed on top of
 * the zip: the both-sides mods (every client needs them too, #8) and any added mods sorted
 * as server-side. With server files built here (#43) they are the mods inside the zip.
 *
 * @param definition  the pack: IDs, versions, and the both-sides mods
 * @param serverMods  those mods by numeric {@code project:file} ID, in install order,
 *                    without duplicates
 * @param unknownMods instance-added mods no side list mentions; empty when all are known
 * @param leftOutMods the instance's mods that aren't in a zip built here, so a new mod can
 *                    be told apart from one that was left out; empty with the author's files
 */
public record ResolvedPack(
        PackDefinition definition,
        List<ModReference> serverMods,
        List<ModReference> unknownMods,
        List<ModReference> leftOutMods) {

    public ResolvedPack {
        Objects.requireNonNull(definition, "definition");
        serverMods = List.copyOf(serverMods);
        unknownMods = List.copyOf(unknownMods);
        leftOutMods = List.copyOf(leftOutMods);
    }

    /**
     * @param definition  the pack, with the author's server files
     * @param serverMods  the mods installed on top of them
     * @param unknownMods added mods no side list mentions
     */
    public ResolvedPack(
            final PackDefinition definition,
            final List<ModReference> serverMods,
            final List<ModReference> unknownMods) {
        this(definition, serverMods, unknownMods, List.of());
    }

    /**
     * @param newServerFiles the zip to run instead
     * @return the same pack with those server files
     */
    public ResolvedPack withServerFiles(final ServerFiles newServerFiles) {
        return new ResolvedPack(definition.withServerFiles(newServerFiles), serverMods, unknownMods, leftOutMods);
    }

    /**
     * Sorts the mods of a pack whose server files are built here.
     *
     * @param sidesByProjectId the side the owner confirmed for each project ID; a mod it
     *                         doesn't mention stays where it is
     * @return the same pack with each mod on the server or left out
     */
    public ResolvedPack withConfirmedSides(final Map<Integer, ModSide> sidesByProjectId) {
        final Predicate<ModReference> isForServer = mod -> sidesByProjectId.containsKey(mod.projectId())
                ? sidesByProjectId.get(mod.projectId()).isOnServer()
                : serverMods.contains(mod);
        final List<ModReference> allMods = Stream.concat(serverMods.stream(), leftOutMods.stream()).toList();
        return new ResolvedPack(
                definition.withBothSidesMods(definition.bothSidesMods().stream()
                        .filter(mod -> sidesByProjectId.getOrDefault(mod.projectId(), ModSide.BOTH) == ModSide.BOTH)
                        .toList()),
                allMods.stream().filter(isForServer).toList(),
                unknownMods,
                allMods.stream().filter(isForServer.negate()).toList());
    }
}
