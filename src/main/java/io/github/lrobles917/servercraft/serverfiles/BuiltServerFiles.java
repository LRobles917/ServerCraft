package io.github.lrobles917.servercraft.serverfiles;

import java.util.List;
import java.util.Objects;

import io.github.lrobles917.servercraft.pack.ServerFiles;

/**
 * A zip ServerCraft just built.
 *
 * @param serverFiles   its SHA-1 and size
 * @param extraJarNames jars that went in although CurseForge doesn't know them, because the
 *                      owner put them in the mods folder by hand
 */
public record BuiltServerFiles(ServerFiles serverFiles, List<String> extraJarNames) {

    public BuiltServerFiles {
        Objects.requireNonNull(serverFiles, "serverFiles");
        extraJarNames = List.copyOf(extraJarNames);
    }
}
