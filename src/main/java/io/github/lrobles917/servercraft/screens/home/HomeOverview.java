package io.github.lrobles917.servercraft.screens.home;

import java.nio.file.Path;

/**
 * What the home screen shows: the launcher's version, the pack it manages, where its
 * files live on this OS, and what is still to come.
 *
 * @param version       the launcher's version
 * @param packName      the modpack the server runs
 * @param dataDirectory the per-OS directory the generated server and its world live in
 * @param logFile       the per-OS log file
 * @param note          what this scaffold can and cannot do yet
 */
public record HomeOverview(
        String version,
        String packName,
        Path dataDirectory,
        Path logFile,
        String note) {
}
