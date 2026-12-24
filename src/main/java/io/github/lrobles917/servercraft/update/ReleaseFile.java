package io.github.lrobles917.servercraft.update;

import java.util.Objects;

/**
 * One file of a GitHub release.
 *
 * @param fileName  its name, e.g. {@code ServerCraft-1.1.0-windows-x64.msi}
 * @param sha256    the SHA-256 GitHub recorded when it was uploaded, in lower-case hex
 * @param sizeBytes its exact size
 */
public record ReleaseFile(String fileName, String sha256, long sizeBytes) {

    public ReleaseFile {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(sha256, "sha256");
    }
}
