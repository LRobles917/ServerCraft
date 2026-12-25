package io.github.lrobles917.servercraft.server;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.runtime.ContainerRuntimeService;
import io.github.lrobles917.servercraft.runtime.RuntimeDetection;

/**
 * Measures, copies and deletes a server's folder (#42). Under rootless Podman its files
 * belong to the container's user, so there copying and deleting go through
 * {@code podman unshare}, which also keeps their owners.
 */
public final class WorldFolderService implements Service {

    private static final Path LOG_FILE = Path.of("logs", "latest.log");
    private static final Duration FOLDER_COMMAND_TIMEOUT = Duration.ofHours(1);
    /** Left free after a copy, so it never fills the disk the desktop runs on. */
    private static final long SPARE_BYTES = 1_000_000_000L;

    private final CommandRunner commandRunner;
    private final BooleanSupplier podmanOwnedCheck;

    /**
     * @param commandRunner runs {@code podman unshare}, injectable for tests
     * @param podmanOwnedCheck says whether this is Linux with Podman, where the files belong
     *                         to the container's user; asked before each copy or deletion
     */
    public WorldFolderService(final CommandRunner commandRunner, final BooleanSupplier podmanOwnedCheck) {
        this.commandRunner = Objects.requireNonNull(commandRunner, "commandRunner");
        this.podmanOwnedCheck = Objects.requireNonNull(podmanOwnedCheck, "podmanOwnedCheck");
    }

    /**
     * @param commandRunner  runs podman when a folder belongs to a container
     * @param runtimeService says whether this PC runs Podman
     * @return the service the app uses
     */
    public static WorldFolderService createFor(
            final CommandRunner commandRunner, final ContainerRuntimeService runtimeService) {
        return new WorldFolderService(commandRunner, () -> isLinux() && isPodman(runtimeService));
    }

    private static boolean isPodman(final ContainerRuntimeService runtimeService) {
        final OperationResult<RuntimeDetection> detectionResult = runtimeService.detectRuntime();
        return detectionResult.isSuccess() && "podman".equals(detectionResult.getValue().runtimeName());
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }

    /**
     * @param worldDirectory the folder the container has as {@code /data}
     * @return its size and when the server last ran. A folder inside that can't be read is
     *         left out of the size; never throws
     */
    public WorldFolderInfo measureFolder(final Path worldDirectory) {
        final AtomicLong sizeBytes = new AtomicLong();
        try {
            Files.walkFileTree(worldDirectory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(final Path file, final BasicFileAttributes attributes) {
                    sizeBytes.addAndGet(attributes.isRegularFile() ? attributes.size() : 0);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(final Path file, final IOException visitException) {
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(final Path folder, final IOException visitException) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (final IOException | SecurityException unreadableFolder) {
            // What was counted so far is the best answer there is.
        }
        return new WorldFolderInfo(sizeBytes.get(), readLastRun(worldDirectory));
    }

    private static Optional<Instant> readLastRun(final Path worldDirectory) {
        try {
            return Optional.of(Files.getLastModifiedTime(worldDirectory.resolve(LOG_FILE)).toInstant());
        } catch (final IOException | SecurityException neverRan) {
            return Optional.empty();
        }
    }

    /**
     * Copies a stopped server's folder. A copy that fails is removed again.
     *
     * @param sourceDirectory the folder to copy
     * @param targetDirectory where the copy goes; it must not exist yet
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> copyFolder(final Path sourceDirectory, final Path targetDirectory) {
        try {
            if (Files.exists(targetDirectory, LinkOption.NOFOLLOW_LINKS)) {
                return OperationResult.failure(copyFailedError(targetDirectory + " already exists"));
            }
            Files.createDirectories(targetDirectory.getParent());
            if (Files.getFileStore(targetDirectory.getParent()).getUsableSpace()
                    < measureFolder(sourceDirectory).sizeBytes() + SPARE_BYTES) {
                return OperationResult.failure(new UserFacingError(
                        "Not enough disk space",
                        "The copy of the world doesn't fit on this disk.",
                        "",
                        "Free some space, or duplicate the server without its world."));
            }
            final OperationResult<Void> copyResult = podmanOwnedCheck.getAsBoolean()
                    ? runUnshare(List.of("cp", "-a", "--reflink=auto", "--",
                            sourceDirectory.toString(), targetDirectory.toString()), "copied")
                    : copyFiles(sourceDirectory, targetDirectory);
            if (copyResult.isFailure()) {
                deleteFolder(targetDirectory);
            }
            return copyResult;
        } catch (final IOException | SecurityException copyException) {
            return OperationResult.failure(copyFailedError(copyException.toString()));
        }
    }

    private static OperationResult<Void> copyFiles(final Path sourceDirectory, final Path targetDirectory) {
        try (Stream<Path> sourceFiles = Files.walk(sourceDirectory)) {
            for (final Path sourceFile : (Iterable<Path>) sourceFiles::iterator) {
                Files.copy(sourceFile, targetDirectory.resolve(sourceDirectory.relativize(sourceFile).toString()),
                        StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
            }
            return OperationResult.success(null);
        } catch (final IOException | java.io.UncheckedIOException | SecurityException copyException) {
            return OperationResult.failure(copyFailedError(copyException.toString()));
        }
    }

    /**
     * Deletes a folder with everything in it. Links are removed, never followed.
     *
     * @param folder the folder to delete; one that isn't there is fine
     * @return success, or a readable error with the folder possibly half deleted; never
     *         throws
     */
    public OperationResult<Void> deleteFolder(final Path folder) {
        if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
            return OperationResult.success(null);
        }
        return podmanOwnedCheck.getAsBoolean()
                ? runUnshare(List.of("rm", "-rf", "--one-file-system", "--", folder.toString()), "deleted")
                : deleteFiles(folder);
    }

    private static OperationResult<Void> deleteFiles(final Path folder) {
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(final Path file, final BasicFileAttributes attributes)
                        throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(final Path visitedFolder, final IOException visitException)
                        throws IOException {
                    if (visitException != null) {
                        throw visitException;
                    }
                    Files.delete(visitedFolder);
                    return FileVisitResult.CONTINUE;
                }
            });
            return OperationResult.success(null);
        } catch (final IOException | SecurityException deleteException) {
            return OperationResult.failure(folderCommandError("deleted", deleteException.toString()));
        }
    }

    private OperationResult<Void> runUnshare(final List<String> folderCommand, final String whatWasDone) {
        final List<String> command = Stream.concat(Stream.of("podman", "unshare"), folderCommand.stream()).toList();
        final OperationResult<CommandOutput> commandResult = commandRunner.run(FOLDER_COMMAND_TIMEOUT, command);
        if (commandResult.isFailure()) {
            return OperationResult.failure(commandResult.getError());
        }
        return commandResult.getValue().exitCode() == 0
                ? OperationResult.success(null)
                : OperationResult.failure(folderCommandError(whatWasDone, commandResult.getValue().output().trim()));
    }

    private static UserFacingError copyFailedError(final String technicalDetail) {
        return folderCommandError("copied", technicalDetail);
    }

    private static UserFacingError folderCommandError(final String whatWasDone, final String technicalDetail) {
        return new UserFacingError(
                "The server's files could not be " + whatWasDone,
                "Not every file of the server could be " + whatWasDone + ".",
                technicalDetail,
                "Close programs that have the folder open, then try again.");
    }
}
