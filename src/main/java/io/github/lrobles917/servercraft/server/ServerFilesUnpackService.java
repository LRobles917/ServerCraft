package io.github.lrobles917.servercraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.download.CurseForgeFileService;

/**
 * Unpacks the pack's server files into the data folder before the container starts (#25).
 * The image can do this itself, but it makes about 2.3 million small reads and writes,
 * and on Docker Desktop each one crosses from the Linux VM to the Windows or macOS disk:
 * the first start sat silent for many minutes and looked frozen.
 *
 * <p>It leaves exactly what the image leaves: {@code manifest.txt}, the list of the pack's
 * files, and {@code .generic_pack.sum}, the zip's checksum. The image finds its own
 * checksum and skips the step, and either side can take over from the other. The checksum
 * is written last, so an unpack that was cut short is done again.
 */
public final class ServerFilesUnpackService implements Service {

    /** The image's record of which zip is unpacked, in {@code sha1sum} format. */
    static final String CHECKSUM_FILE_NAME = ".generic_pack.sum";

    /** The image's list of the pack's files, so the next version can remove them. */
    static final String MANIFEST_FILE_NAME = "manifest.txt";

    /** Where the image unpacks; an interrupted start leaves up to 390 MB here. */
    private static final Path IMAGE_SCRATCH_FOLDER = Path.of(".tmp", "generic_pack_base");

    /** The image finds the pack's top folder by looking for one of these. */
    private static final Set<String> CONTENT_FOLDER_NAMES = Set.of("mods", "plugins", "config");
    private static final int CONTENT_FOLDER_SEARCH_DEPTH = 3;

    /** The image writes its own from the EULA setting. */
    private static final String EULA_FILE_NAME = "eula.txt";

    /**
     * Creating a file costs about as much as writing this many bytes. The pack is
     * thousands of tiny files, then a few hundred big ones, so neither count alone
     * gives an even percentage.
     */
    private static final long FILE_CREATION_COST_BYTES = 64 * 1024;
    private static final int PROGRESS_STEP_PERCENT = 10;

    private final Path dataFolder;

    /**
     * @param hostPaths where the server's files live
     */
    public ServerFilesUnpackService(final HostPaths hostPaths) {
        this.dataFolder = Objects.requireNonNull(hostPaths, "hostPaths").getServerWorldDirectory();
    }

    /**
     * Makes sure the data folder holds this zip's files. The container must be stopped.
     *
     * @param serverFilesZip   the verified server-files zip
     * @param progressReporter receives lines for the log while files are being unpacked,
     *                         on the calling thread
     * @return what was done, or a readable error; never throws
     */
    public OperationResult<ServerFilesUnpackOutcome> unpackServerFiles(
            final Path serverFilesZip, final Consumer<String> progressReporter) {
        Objects.requireNonNull(serverFilesZip, "serverFilesZip");
        Objects.requireNonNull(progressReporter, "progressReporter");
        try {
            final String checksumLine = CurseForgeFileService.computeSha1(serverFilesZip)
                    + "  " + ComposeWriterService.SERVER_FILES_CONTAINER_PATH + "\n";
            if (!Files.isDirectory(dataFolder)) {
                Files.createDirectories(dataFolder);
            }
            // The real path, so a data folder that is itself a link to another disk works.
            final Path realDataFolder = dataFolder.toRealPath();
            if (isAlreadyUnpacked(realDataFolder, checksumLine)) {
                return OperationResult.success(ServerFilesUnpackOutcome.ALREADY_UNPACKED);
            }
            if (!Files.isWritable(realDataFolder)) {
                return OperationResult.success(ServerFilesUnpackOutcome.LEFT_TO_CONTAINER);
            }
            try (ZipFile zipFile = new ZipFile(serverFilesZip.toFile())) {
                return unpackZip(zipFile, realDataFolder, checksumLine, progressReporter);
            }
        } catch (final ZipException | InvalidPathException unusableZip) {
            return OperationResult.failure(createUnusableZipError(serverFilesZip, unusableZip.toString()));
        } catch (final IOException | SecurityException unpackException) {
            return OperationResult.failure(new UserFacingError(
                    "The server files could not be unpacked",
                    "ServerCraft could not write the pack's files into the server's data folder.",
                    unpackException.toString(),
                    "Check that the disk has room (several GB for a big pack) and that no other program is using "
                            + dataFolder + ", then press Start again."));
        }
    }

    private OperationResult<ServerFilesUnpackOutcome> unpackZip(
            final ZipFile zipFile,
            final Path realDataFolder,
            final String checksumLine,
            final Consumer<String> progressReporter) throws IOException {
        final Optional<Map<String, ZipEntry>> packFilesResult = findPackFiles(zipFile, realDataFolder);
        if (packFilesResult.isEmpty()) {
            return OperationResult.failure(createUnusableZipError(
                    Path.of(zipFile.getName()), "no mods or config folder, or a path outside the data folder"));
        }
        final Map<String, ZipEntry> packFiles = packFilesResult.get();
        if (isAnyFolderLinkedOutside(realDataFolder, packFiles.keySet())) {
            // Inside the container such a link can't reach the host's files; here it could.
            return OperationResult.success(ServerFilesUnpackOutcome.LEFT_TO_CONTAINER);
        }
        progressReporter.accept(String.format(
                "Unpacking the server files (%,d files). This happens once per pack version.", packFiles.size()));
        Files.deleteIfExists(realDataFolder.resolve(CHECKSUM_FILE_NAME));
        removeFilesOfPreviousPack(realDataFolder, packFiles.keySet());
        Files.writeString(realDataFolder.resolve(MANIFEST_FILE_NAME),
                String.join("\n", packFiles.keySet()) + "\n", StandardCharsets.UTF_8);
        writePackFiles(zipFile, realDataFolder, packFiles, progressReporter);
        deleteImageScratchFolder(realDataFolder);
        Files.writeString(realDataFolder.resolve(CHECKSUM_FILE_NAME), checksumLine, StandardCharsets.UTF_8);
        return OperationResult.success(ServerFilesUnpackOutcome.UNPACKED);
    }

    private static boolean isAlreadyUnpacked(final Path realDataFolder, final String checksumLine)
            throws IOException {
        final Path checksumFile = realDataFolder.resolve(CHECKSUM_FILE_NAME);
        return Files.isReadable(checksumFile)
                && Files.readString(checksumFile, StandardCharsets.ISO_8859_1).equals(checksumLine);
    }

    /**
     * Lists the pack's files by their path in the data folder, always with {@code /}. A
     * folder wrapped around the whole pack is dropped, as the image does.
     *
     * @return the files, or empty when the zip has no pack in it or a path leads outside
     */
    private static Optional<Map<String, ZipEntry>> findPackFiles(
            final ZipFile zipFile, final Path realDataFolder) {
        final List<? extends ZipEntry> fileEntries = zipFile.stream()
                .filter(entry -> !entry.isDirectory())
                .toList();
        final Optional<String> contentPrefix = findContentPrefix(
                fileEntries.stream().map(ZipEntry::getName).toList());
        if (contentPrefix.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, ZipEntry> packFiles = new LinkedHashMap<>();
        for (final ZipEntry fileEntry : fileEntries) {
            if (!isInsideFolder(realDataFolder, fileEntry.getName())) {
                return Optional.empty();
            }
            if (!fileEntry.getName().startsWith(contentPrefix.get())) {
                continue;
            }
            final String relativePath = fileEntry.getName().substring(contentPrefix.get().length());
            if (!isInsideFolder(realDataFolder, relativePath)) {
                return Optional.empty();
            }
            if (!relativePath.equals(EULA_FILE_NAME)) {
                packFiles.put(relativePath, fileEntry);
            }
        }
        return Optional.of(packFiles);
    }

    /**
     * @return what comes before the shallowest {@code mods}, {@code plugins} or
     *         {@code config} folder: "" or a path ending in {@code /}
     */
    private static Optional<String> findContentPrefix(final Collection<String> entryNames) {
        for (int depth = 0; depth < CONTENT_FOLDER_SEARCH_DEPTH; depth++) {
            for (final String entryName : entryNames) {
                final String[] pathParts = entryName.split("/");
                if (depth < pathParts.length - 1 && CONTENT_FOLDER_NAMES.contains(pathParts[depth])) {
                    final String parentPath = String.join("/", List.of(pathParts).subList(0, depth));
                    return Optional.of(parentPath.isEmpty() ? "" : parentPath + "/");
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isInsideFolder(final Path folder, final String relativePath) {
        final Path target = folder.resolve(relativePath).normalize();
        return target.startsWith(folder) && !target.equals(folder);
    }

    /**
     * The container's mods can create links in the data folder. Following one from here
     * could write or delete files anywhere the user can.
     */
    private static boolean isAnyFolderLinkedOutside(
            final Path realDataFolder, final Collection<String> relativePaths) throws IOException {
        final Set<Path> checkedFolders = new HashSet<>();
        for (final String relativePath : relativePaths) {
            final Path parentFolder = realDataFolder.resolve(relativePath).normalize().getParent();
            if (checkedFolders.add(parentFolder) && isLinkedOutside(realDataFolder, parentFolder)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLinkedOutside(final Path realDataFolder, final Path folder) throws IOException {
        Path existingFolder = folder;
        while (!Files.exists(existingFolder)) {
            existingFolder = existingFolder.getParent();
        }
        return !existingFolder.toRealPath().startsWith(realDataFolder);
    }

    /**
     * Removes what the previous pack version put there and this one doesn't have, so an
     * old mod never loads next to its replacement. Everything else, such as the world, is
     * not in the list and stays.
     */
    private static void removeFilesOfPreviousPack(
            final Path realDataFolder, final Set<String> currentPackFiles) throws IOException {
        final Path manifestFile = realDataFolder.resolve(MANIFEST_FILE_NAME);
        if (!Files.isRegularFile(manifestFile)) {
            return;
        }
        final List<String> removedPaths = new ArrayList<>(Files.readAllLines(manifestFile, StandardCharsets.UTF_8));
        removedPaths.removeAll(currentPackFiles);
        for (final String removedPath : removedPaths) {
            if (removedPath.isBlank() || !isInsideFolder(realDataFolder, removedPath)) {
                continue;
            }
            final Path removedFile = realDataFolder.resolve(removedPath).normalize();
            if (!Files.isRegularFile(removedFile, LinkOption.NOFOLLOW_LINKS)
                    || isLinkedOutside(realDataFolder, removedFile.getParent())) {
                continue;
            }
            Files.delete(removedFile);
            deleteEmptyFolders(realDataFolder, removedFile.getParent());
        }
    }

    private static void deleteEmptyFolders(final Path realDataFolder, final Path startFolder) throws IOException {
        Path folder = startFolder;
        try {
            while (!folder.equals(realDataFolder)) {
                Files.delete(folder);
                folder = folder.getParent();
            }
        } catch (final DirectoryNotEmptyException folderStillInUse) {
            // Other files live here, so this folder and the ones above it stay.
        }
    }

    private static void writePackFiles(
            final ZipFile zipFile,
            final Path realDataFolder,
            final Map<String, ZipEntry> packFiles,
            final Consumer<String> progressReporter) throws IOException {
        final long totalCost = packFiles.values().stream()
                .mapToLong(ServerFilesUnpackService::getUnpackCost).sum();
        long finishedCost = 0;
        int nextReportedPercent = PROGRESS_STEP_PERCENT;
        for (final Map.Entry<String, ZipEntry> packFile : packFiles.entrySet()) {
            final Path targetFile = realDataFolder.resolve(packFile.getKey()).normalize();
            Files.createDirectories(targetFile.getParent());
            try (InputStream entryStream = zipFile.getInputStream(packFile.getValue())) {
                Files.copy(entryStream, targetFile, StandardCopyOption.REPLACE_EXISTING);
            }
            finishedCost += getUnpackCost(packFile.getValue());
            final int finishedPercent = (int) (finishedCost * 100 / totalCost);
            if (finishedPercent >= nextReportedPercent) {
                progressReporter.accept("Unpacking the server files: " + finishedPercent + "%");
                nextReportedPercent = (finishedPercent / PROGRESS_STEP_PERCENT + 1) * PROGRESS_STEP_PERCENT;
            }
        }
    }

    private static long getUnpackCost(final ZipEntry packFile) {
        return FILE_CREATION_COST_BYTES + Math.max(0, packFile.getSize());
    }

    /**
     * The image only cleans this up when it unpacks again, which it no longer will.
     */
    private static void deleteImageScratchFolder(final Path realDataFolder) throws IOException {
        final Path scratchFolder = realDataFolder.resolve(IMAGE_SCRATCH_FOLDER);
        if (!Files.isDirectory(scratchFolder, LinkOption.NOFOLLOW_LINKS)
                || isLinkedOutside(realDataFolder, scratchFolder)) {
            return;
        }
        Files.walkFileTree(scratchFolder, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(final Path file, final BasicFileAttributes attributes)
                    throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(final Path folder, final IOException visitException)
                    throws IOException {
                if (visitException != null) {
                    throw visitException;
                }
                Files.delete(folder);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static UserFacingError createUnusableZipError(final Path serverFilesZip, final String technicalDetail) {
        return new UserFacingError(
                "The server files could not be unpacked",
                "The downloaded server-files zip can't be used.",
                serverFilesZip + ": " + technicalDetail,
                "Delete that file and press Start again, so ServerCraft downloads a new copy.");
    }
}
