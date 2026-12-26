package io.github.lrobles917.servercraft.instance;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import io.github.lrobles917.servercraft.pack.ModReference;

/**
 * An enabled mod of a CurseForge instance, with what building server files needs (#43).
 *
 * @param reference the mod's name and numeric IDs
 * @param fileName  its jar in the instance's {@code mods} folder
 * @param sha1      the jar's SHA-1 as CurseForge records it, when it does
 * @param slug      the mod's name in its CurseForge address, e.g. "jade"; blank when the
 *                  instance has no address for it
 * @param tags      what its author tagged the file with, such as "Client" and "Server"
 */
public record InstalledMod(
        ModReference reference, String fileName, Optional<String> sha1, String slug, Set<String> tags) {

    public InstalledMod {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(sha1, "sha1");
        Objects.requireNonNull(slug, "slug");
        tags = Set.copyOf(tags);
    }
}
