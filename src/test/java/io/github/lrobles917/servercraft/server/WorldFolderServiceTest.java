package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link WorldFolderService}: a copy is whole or absent, links are never followed, and
 * Podman's files are only touched through {@code podman unshare}.
 */
class WorldFolderServiceTest {

    @TempDir
    Path temporaryDirectory;

    private final List<List<String>> recordedCommands = new ArrayList<>();
    private int commandExitCode;
    private Path worldDirectory;
    private Path copyDirectory;

    @BeforeEach
    void writeWorld() throws IOException {
        worldDirectory = Files.createDirectories(temporaryDirectory.resolve("first/data"));
        copyDirectory = temporaryDirectory.resolve("servers/copy/data");
        Files.createDirectories(worldDirectory.resolve("world/region"));
        Files.writeString(worldDirectory.resolve("world/region/r.0.0.mca"), "12345");
        Files.writeString(worldDirectory.resolve("server.properties"), "abc");
    }

    private WorldFolderService service(final boolean isPodmanOwned) {
        return new WorldFolderService((timeout, command) -> {
            recordedCommands.add(command);
            return OperationResult.success(new CommandOutput(commandExitCode, "cp: no"));
        }, () -> isPodmanOwned);
    }

    @Test
    void measuringAddsUpTheFilesAndReadsWhenItLastRan() throws IOException {
        assertEquals(new WorldFolderInfo(8, Optional.empty()), service(true).measureFolder(worldDirectory));
        assertEquals(new WorldFolderInfo(0, Optional.empty()), service(true).measureFolder(copyDirectory));

        final Path logFile = worldDirectory.resolve("logs/latest.log");
        Files.createDirectories(logFile.getParent());
        Files.writeString(logFile, "Done");
        assertEquals(new WorldFolderInfo(12, Optional.of(Files.getLastModifiedTime(logFile).toInstant())),
                service(true).measureFolder(worldDirectory));
    }

    @Test
    void copyingAndDeletingWithoutPodman() throws IOException {
        final Path outsideFile = Files.writeString(temporaryDirectory.resolve("outside.txt"), "keep");
        Files.createSymbolicLink(worldDirectory.resolve("link"), outsideFile);

        assertTrue(service(false).copyFolder(worldDirectory, copyDirectory).isSuccess());

        assertEquals("12345", Files.readString(copyDirectory.resolve("world/region/r.0.0.mca")));
        assertTrue(Files.isSymbolicLink(copyDirectory.resolve("link")));
        assertTrue(service(false).deleteFolder(copyDirectory).isSuccess());
        assertFalse(Files.exists(copyDirectory));
        assertEquals("keep", Files.readString(outsideFile));
        assertEquals("12345", Files.readString(worldDirectory.resolve("world/region/r.0.0.mca")));
        assertTrue(service(false).deleteFolder(copyDirectory).isSuccess(), "nothing left to delete is fine");
        assertEquals(List.of(), recordedCommands);
    }

    @Test
    void podmansFilesAreCopiedAndDeletedAsTheContainersUser() {
        assertTrue(service(true).copyFolder(worldDirectory, copyDirectory).isSuccess());
        assertTrue(service(true).deleteFolder(worldDirectory).isSuccess());

        assertEquals(List.of(
                List.of("podman", "unshare", "cp", "-a", "--reflink=auto", "--",
                        worldDirectory.toString(), copyDirectory.toString()),
                List.of("podman", "unshare", "rm", "-rf", "--one-file-system", "--", worldDirectory.toString())),
                recordedCommands);
    }

    @Test
    void aFailedCopyIsAReadableErrorAndAnExistingFolderIsNeverOverwritten() throws IOException {
        commandExitCode = 1;
        final OperationResult<Void> failedCopy = service(true).copyFolder(worldDirectory, copyDirectory);
        assertEquals("The server's files could not be copied", failedCopy.getError().getErrorTitle());
        assertEquals("cp: no", failedCopy.getError().getTechnicalDetail());

        Files.createDirectories(copyDirectory);
        Files.writeString(copyDirectory.resolve("mine.txt"), "mine");
        assertTrue(service(false).copyFolder(worldDirectory, copyDirectory).isFailure());
        assertEquals("mine", Files.readString(copyDirectory.resolve("mine.txt")));
    }
}
