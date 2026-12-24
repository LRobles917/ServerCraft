package io.github.lrobles917.servercraft.pack;

import java.util.List;

/**
 * The pack as it applies to one machine's server: its definition, the complete list of
 * mods the server must install on top of the server-files zip — the both-sides mods
 * (every client needs them too, #8) and any instance-added mods classified as
 * server-side — and the mods nobody has classified yet, which the owner is asked
 * about instead of guessed for.
 *
 * @param definition  the pack: IDs, versions, and the both-sides mods
 * @param serverMods  every mod the server installs by numeric {@code project:file} ID,
 *                    in install order, without duplicates
 * @param unknownMods instance-added mods no side list mentions; empty when all are known
 */
public record ResolvedPack(
        PackDefinition definition,
        List<ModReference> serverMods,
        List<ModReference> unknownMods) {

    public ResolvedPack {
        serverMods = List.copyOf(serverMods);
        unknownMods = List.copyOf(unknownMods);
    }
}
