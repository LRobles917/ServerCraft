package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.lrobles917.servercraft.instance.InstanceFixtures;
import io.github.lrobles917.servercraft.pack.BuiltInPackSource;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ResolvedPack;

/**
 * The logs in the resources are cut from real failed starts: Sodium on a server, and a
 * library missing on NeoForge 1.21.1 and Forge 1.18.2.
 */
class StartFailureServiceTest {

    private static final ModReference BROKEN = new ModReference(1, 10, "The Mod");
    private static final ModReference OTHER = new ModReference(2, 20, "Another Mod");

    @TempDir
    private Path directory;
    private final StartFailureService startFailureService = new StartFailureService();

    private static List<String> readLog(final String logName) throws IOException {
        try (InputStream logStream = StartFailureServiceTest.class.getResourceAsStream(logName)) {
            return new String(logStream.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
    }

    /** Server files with the two mods, whose jars have the given IDs. */
    private Optional<StartFailure> diagnose(
            final List<String> logLines, final String brokenId, final String otherId,
            final Map<ModReference, Path> leftOut)
            throws IOException {
        final Path zipFile = directory.resolve("server-files.zip");
        final Map<ModReference, String> idsByMod = new LinkedHashMap<>();
        idsByMod.put(OTHER, otherId);
        idsByMod.put(BROKEN, brokenId);
        try (ZipOutputStream zipStream = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            for (final Map.Entry<ModReference, String> mod : idsByMod.entrySet()) {
                final Path jarFile = directory.resolve(mod.getValue() + ".jar");
                InstanceFixtures.writeModJar(jarFile, mod.getValue(), false);
                final ZipEntry entry = new ZipEntry("mods/" + mod.getValue() + "-1.0.jar");
                entry.setComment(mod.getKey().projectId() + ":" + mod.getKey().fileId());
                zipStream.putNextEntry(entry);
                zipStream.write(Files.readAllBytes(jarFile));
                zipStream.closeEntry();
            }
        }
        return startFailureService.diagnose(logLines, new ResolvedPack(
                BuiltInPackSource.getPackDefinition(), List.of(BROKEN, OTHER), List.of()), zipFile, leftOut);
    }

    @Test
    void aModThatNeedsTheGameIsNamed() throws IOException {
        final StartFailure failure = diagnose(
                readLog("client-mod-crash.log.txt"), "sodium_service", "lithium", Map.of()).orElseThrow();

        assertEquals(new StartFailure(StartFailure.Fix.LEAVE_OUT, List.of(BROKEN),
                "The Mod only works in the game, not on a server."), failure);
    }

    @Test
    void aLibraryThatWasLeftOutIsPutBack() throws IOException {
        final Path libraryJar = directory.resolve("library.jar");
        final ModReference library = new ModReference(3, 30, "The Library");
        for (final String[] logAndIds : new String[][] {
                {"missing-library-neoforge.log.txt", "everycomp", "moonlight"},
                {"missing-library-forge.log.txt", "botania", "curios"}}) {
            InstanceFixtures.writeModJar(libraryJar, logAndIds[2], false);

            assertEquals(Optional.of(new StartFailure(StartFailure.Fix.PUT_BACK, List.of(library),
                            "The Library was left out, but other mods on the server need it.")),
                    diagnose(readLog(logAndIds[0]), logAndIds[1], "other", Map.of(library, libraryJar)));
            assertEquals(Optional.of(new StartFailure(StartFailure.Fix.LEAVE_OUT, List.of(BROKEN),
                            "The Mod needs " + logAndIds[2] + ", which your instance doesn't have.")),
                    diagnose(readLog(logAndIds[0]), logAndIds[1], "other", Map.of()));
        }
    }

    @Test
    void theLoadersOwnWordsAndForgeFramesNameTheModToo() throws IOException {
        assertEquals(List.of(BROKEN), diagnose(List.of(
                "[init] Running as uid=1000",
                "\tMod File: /data/mods/broken-1.0.jar",
                "mc-server-runner\tDone"), "broken", "other", Map.of()).orElseThrow().mods());
        assertEquals(List.of(BROKEN), diagnose(List.of(
                "[init] Running as uid=1000",
                "Could not execute entrypoint stage 'main' due to errors, provided by 'broken' at 'a.B'!",
                "mc-server-runner\tDone"), "broken", "other", Map.of()).orElseThrow().mods());
        assertEquals(List.of(BROKEN), diagnose(List.of(
                "[init] Running as uid=1000",
                "java.lang.IllegalStateException: early and harmless",
                "\tat a.Other.run(Other.java:1) ~[other-1.0.jar%2312!/:1.0] {}",
                "java.lang.IllegalStateException: the one it ended on",
                "\tat java.lang.Thread.run(Thread.java:1) ~[?:?] {}",
                "\tat a.Broken.run(Broken.java:1) ~[broken-1.0.jar%23198!/:1.0] {re:classloading}",
                "mc-server-runner\tDone"), "broken", "other", Map.of()).orElseThrow().mods());
    }

    @Test
    void anOrdinaryStopPointsToNothing() throws IOException {
        assertEquals(Optional.empty(), diagnose(List.of(
                "[init] Running as uid=1000",
                "java.lang.IllegalStateException: an old one, from an earlier start",
                "\tat a.Broken.run(Broken.java:1) ~[broken-1.0.jar%23198!/:1.0] {}",
                "mc-server-runner\tDone",
                "[init] Running as uid=1000",
                "All dimensions are saved",
                "mc-server-runner\tDone"), "broken", "other", Map.of()));
    }

    @Test
    void theEndOfTheServerIsRecognised() throws IOException {
        assertTrue(readLog("client-mod-crash.log.txt").stream().anyMatch(startFailureService::isServerEndedLine));
        assertTrue(readLog("missing-library-forge.log.txt").stream().anyMatch(startFailureService::isServerEndedLine));
        assertFalse(startFailureService.isServerEndedLine(
                "[Server thread/INFO]: Done (12.3s)! For help, type \"help\""));
    }
}
