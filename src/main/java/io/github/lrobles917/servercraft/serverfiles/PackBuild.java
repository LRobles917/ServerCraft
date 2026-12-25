package io.github.lrobles917.servercraft.serverfiles;

import java.util.List;
import java.util.Objects;

import io.github.lrobles917.servercraft.pack.ResolvedPack;

/**
 * A pack with the server files ServerCraft built for it (#43).
 *
 * @param pack          the pack, ready to store with a server
 * @param extraJarNames jars in it that CurseForge doesn't know
 */
public record PackBuild(ResolvedPack pack, List<String> extraJarNames) {

    public PackBuild {
        Objects.requireNonNull(pack, "pack");
        extraJarNames = List.copyOf(extraJarNames);
    }

    /**
     * @return how many mods it has, e.g. "121 mods on the server, 39 left out."
     */
    public String describe() {
        return pack.serverMods().size() + " mods on the server, " + pack.leftOutMods().size() + " left out."
                + (extraJarNames.isEmpty() ? "" : " It also has " + String.join(", ", extraJarNames)
                        + " from the mods folder, which CurseForge doesn't know.");
    }
}
