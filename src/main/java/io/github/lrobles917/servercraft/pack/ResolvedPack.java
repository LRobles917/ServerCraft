package io.github.lrobles917.servercraft.pack;

import java.util.List;

/**
 * The pack as it applies to one machine's server: the profile, plus the complete list of
 * mods the server must install on top of the server-files zip — the both-sides mods
 * (every client needs them too, #8) and any instance-added mods classified as
 * server-side.
 *
 * @param profile    the pack profile: IDs, versions, and the both-sides mods
 * @param serverMods every mod the server installs by numeric {@code project:file} ID,
 *                   in install order, without duplicates
 */
public record ResolvedPack(PackProfile profile, List<ModReference> serverMods) {

    public ResolvedPack {
        serverMods = List.copyOf(serverMods);
    }
}
