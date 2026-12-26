package io.github.lrobles917.servercraft.serverfiles;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.instance.InstalledMod;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.ModJarReader;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.pack.ServerFiles;

/**
 * Builds the server files of a pack whose author publishes none (#43): a zip like the ones
 * authors publish, with the chosen mods and the pack's configs and scripts. It is only read
 * from the instance, never written there, and the zip never leaves this PC.
 *
 * <p>Only the folders in {@link #CONTENT_FOLDERS} are taken, so worlds, logs, screenshots,
 * options and accounts can't end up in it. The same mods and configs always give the same
 * zip, and so the same SHA-1, which names its folder.
 */
public final class ServerFilesBuildService implements Service {

    /** What a server needs besides the mods; the rest of an instance is the player's own. */
    static final List<String> CONTENT_FOLDERS = List.of(
            "config", "defaultconfigs", "kubejs", "scripts", "datapacks",
            "global_packs", "moonlight-global-datapacks");

    private static final String MODS_FOLDER = "mods";
    private static final String JAR_ENDING = ".jar";

    /** Config files of client mods that hold sign-ins: In-Game Account Switcher, ReAuth. */
    private static final Set<String> SIGN_IN_FILE_NAMES =
            Set.of("ias.json", "ias", ".ias", "resourceful-config-web.json");
    private static final String SIGN_IN_FILE_START = "reauth";

    /** Every entry has the same date, so building twice gives the same zip. */
    private static final LocalDateTime ENTRY_TIME = LocalDateTime.of(2000, 1, 1, 0, 0);

    private static final String PARTIAL_FILE_NAME = "building.part";

    /** Room left on the disk after writing the zip. */
    private static final long SPARE_BYTES = 200_000_000L;

    private final Path buildsFolder;
    private final Path composeFile;
    private final ModJarReader modJarReader = new ModJarReader();

    /** One file of the zip: where it comes from and what CurseForge says about it. */
    private record SourceFile(Path file, Optional<InstalledMod> mod) {
    }

    /** Thrown inside to stop a build with a readable error. */
    private static final class BuildStoppedException extends RuntimeException {

        private static final long serialVersionUID = 1L;
        private final transient UserFacingError error;

        BuildStoppedException(final UserFacingError error) {
            super(error.getErrorMessage());
            this.error = error;
        }
    }

    /** Writes the entries of a zip. */
    private interface ZipContent {

        void writeTo(ZipOutputStream zipStream) throws IOException;
    }

    /**
     * @param dataDirectory ServerCraft's data folder, which keeps the zips
     */
    public ServerFilesBuildService(final Path dataDirectory) {
        this.buildsFolder = Objects.requireNonNull(dataDirectory, "dataDirectory")
                .resolve(HostPaths.BUILT_SERVER_FILES_FOLDER);
        this.composeFile = dataDirectory.resolve("compose.yaml");
    }

    /**
     * Builds the zip. Copying a big pack takes up to a minute.
     *
     * @param instance the CurseForge instance to take the files from
     * @param pack     which of its mods go on the server, as the owner confirmed
     * @return the zip, or a readable error with nothing left behind; never throws
     */
    public OperationResult<BuiltServerFiles> buildServerFiles(final InstanceInfo instance, final ResolvedPack pack) {
        Objects.requireNonNull(instance, "instance");
        Objects.requireNonNull(pack, "pack");
        final List<String> extraJarNames = new ArrayList<>();
        try {
            final Map<String, SourceFile> sourceFiles = new TreeMap<>();
            collectMods(instance, pack, sourceFiles, extraJarNames);
            for (final String contentFolder : CONTENT_FOLDERS) {
                collectContent(instance.directory(), contentFolder, sourceFiles);
            }
            long totalBytes = 0;
            for (final SourceFile sourceFile : sourceFiles.values()) {
                totalBytes += Files.size(sourceFile.file());
            }
            requireDiskSpace(totalBytes);
            return writeZip(zipStream -> {
                for (final Map.Entry<String, SourceFile> sourceFile : sourceFiles.entrySet()) {
                    writeFile(zipStream, sourceFile.getKey(), sourceFile.getValue());
                }
            }).map(serverFiles -> new BuiltServerFiles(serverFiles, extraJarNames));
        } catch (final BuildStoppedException stoppedBuild) {
            return OperationResult.failure(stoppedBuild.error);
        } catch (final IOException | UncheckedIOException | SecurityException buildException) {
            return OperationResult.failure(createBuildError(buildException));
        }
    }

    /**
     * Makes a new zip from one built earlier, without needing the instance for what stays.
     *
     * @param serverFiles   the zip to start from, which stays as it is
     * @param removedMods   the mods to leave out
     * @param addedMods     the mods to put in
     * @param modsDirectory the folder the added mods' jars are in
     * @return the new zip, or a readable error; never throws
     */
    public OperationResult<ServerFiles> changeMods(
            final ServerFiles serverFiles,
            final Set<ModReference> removedMods,
            final List<InstalledMod> addedMods,
            final Path modsDirectory) {
        final Set<String> removedKeys = removedMods.stream()
                .map(ServerFilesBuildService::createModKey)
                .collect(Collectors.toSet());
        final Path currentZip = findZip(serverFiles);
        try (ZipFile zipFile = new ZipFile(currentZip.toFile())) {
            requireDiskSpace(Files.size(currentZip));
            final Map<String, ZipEntry> keptEntries = new TreeMap<>();
            zipFile.stream()
                    .filter(entry -> entry.getComment() == null || !removedKeys.contains(entry.getComment()))
                    .forEach(entry -> keptEntries.put(entry.getName(), entry));
            final Map<String, SourceFile> addedFiles = new TreeMap<>();
            for (final InstalledMod addedMod : addedMods) {
                addMod(modsDirectory, addedMod, addedFiles);
            }
            final Set<String> allNames = new TreeSet<>(keptEntries.keySet());
            allNames.addAll(addedFiles.keySet());
            return writeZip(zipStream -> {
                for (final String entryName : allNames) {
                    if (addedFiles.containsKey(entryName)) {
                        writeFile(zipStream, entryName, addedFiles.get(entryName));
                        continue;
                    }
                    final ZipEntry keptEntry = keptEntries.get(entryName);
                    zipStream.putNextEntry(createEntry(entryName, Optional.ofNullable(keptEntry.getComment())));
                    try (InputStream entryStream = zipFile.getInputStream(keptEntry)) {
                        entryStream.transferTo(zipStream);
                    }
                    zipStream.closeEntry();
                }
            });
        } catch (final BuildStoppedException stoppedBuild) {
            return OperationResult.failure(stoppedBuild.error);
        } catch (final IOException | SecurityException changeException) {
            return OperationResult.failure(createBuildError(changeException));
        }
    }

    /**
     * @param serverFiles a zip built here
     * @return where it is
     */
    public Path findZip(final ServerFiles serverFiles) {
        return buildsFolder.resolve(serverFiles.sha1().orElse("not-built")).resolve(HostPaths.SERVER_FILES_ZIP_NAME);
    }

    /**
     * Deletes the zips no server uses. One named in the
     * current compose.yaml stays: a container that restarts by itself needs it.
     *
     * @param usedServerFiles the server files of every saved server
     */
    public void deleteUnusedZips(final List<ServerFiles> usedServerFiles) {
        final Set<String> usedNames = usedServerFiles.stream()
                .flatMap(serverFiles -> serverFiles.sha1().stream())
                .collect(Collectors.toSet());
        try {
            if (!Files.isDirectory(buildsFolder)) {
                return;
            }
            final String composeText = Files.isRegularFile(composeFile) ? Files.readString(composeFile) : "";
            final List<Path> buildFolders;
            try (Stream<Path> children = Files.list(buildsFolder)) {
                buildFolders = children.filter(Files::isDirectory).toList();
            }
            for (final Path buildFolder : buildFolders) {
                final String folderName = buildFolder.getFileName().toString();
                if (!usedNames.contains(folderName) && !composeText.contains(folderName)) {
                    Files.deleteIfExists(buildFolder.resolve(HostPaths.SERVER_FILES_ZIP_NAME));
                    Files.deleteIfExists(buildFolder);
                }
            }
        } catch (final IOException | UncheckedIOException | SecurityException leftoverFile) {
            // Only disk space is lost, and the next build tries again.
        }
    }

    private void collectMods(
            final InstanceInfo instance,
            final ResolvedPack pack,
            final Map<String, SourceFile> sourceFiles,
            final List<String> extraJarNames) throws IOException {
        final Path modsDirectory = instance.directory().resolve(MODS_FOLDER);
        final Set<String> recordedNames = new HashSet<>();
        for (final InstalledMod installedMod : instance.installedMods()) {
            recordedNames.add(installedMod.fileName());
            if (pack.serverMods().contains(installedMod.reference())) {
                addMod(modsDirectory, installedMod, sourceFiles);
            }
        }
        if (!Files.isDirectory(modsDirectory)) {
            return;
        }
        final List<Path> unrecordedJars;
        try (Stream<Path> children = Files.list(modsDirectory)) {
            unrecordedJars = children
                    .filter(file -> file.getFileName().toString().endsWith(JAR_ENDING))
                    .filter(file -> !recordedNames.contains(file.getFileName().toString()))
                    .filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    .sorted()
                    .toList();
        }
        for (final Path unrecordedJar : unrecordedJars) {
            if (modJarReader.readJar(unrecordedJar).side().filter(ModSide.CLIENT::equals).isEmpty()) {
                final String jarName = unrecordedJar.getFileName().toString();
                sourceFiles.put(MODS_FOLDER + "/" + jarName, new SourceFile(unrecordedJar, Optional.empty()));
                extraJarNames.add(jarName);
            }
        }
    }

    private static void addMod(
            final Path modsDirectory, final InstalledMod installedMod, final Map<String, SourceFile> sourceFiles) {
        final Path jarFile = modsDirectory.resolve(installedMod.fileName()).normalize();
        if (!modsDirectory.normalize().equals(jarFile.getParent()) || !Files.isRegularFile(jarFile)) {
            throw new BuildStoppedException(createDamagedModError(
                    installedMod, "is missing from the instance", jarFile.toString()));
        }
        sourceFiles.put(MODS_FOLDER + "/" + installedMod.fileName(),
                new SourceFile(jarFile, Optional.of(installedMod)));
    }

    /** Links are left out: they can lead anywhere on this PC. */
    private static void collectContent(
            final Path instanceDirectory, final String folderName, final Map<String, SourceFile> sourceFiles)
            throws IOException {
        final Path contentFolder = instanceDirectory.resolve(folderName);
        if (!Files.isDirectory(contentFolder, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (Stream<Path> files = Files.walk(contentFolder)) {
            files.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).forEach(file -> {
                final List<String> nameParts = new ArrayList<>();
                instanceDirectory.relativize(file).forEach(namePart -> nameParts.add(namePart.toString()));
                if (nameParts.stream().noneMatch(ServerFilesBuildService::isSignInFile)) {
                    sourceFiles.put(String.join("/", nameParts), new SourceFile(file, Optional.empty()));
                }
            });
        }
    }

    private static boolean isSignInFile(final String fileName) {
        final String lowerCaseName = fileName.toLowerCase(Locale.ROOT);
        return SIGN_IN_FILE_NAMES.contains(lowerCaseName) || lowerCaseName.startsWith(SIGN_IN_FILE_START);
    }

    private void requireDiskSpace(final long neededBytes) throws IOException {
        Files.createDirectories(buildsFolder);
        final long freeBytes = Files.getFileStore(buildsFolder).getUsableSpace();
        if (freeBytes < neededBytes + SPARE_BYTES) {
            throw new BuildStoppedException(new UserFacingError(
                    "Not enough disk space",
                    String.format(Locale.ROOT, "The server files need %.1f GB, and %.1f GB is free.",
                            (neededBytes + SPARE_BYTES) / 1e9, freeBytes / 1e9),
                    buildsFolder.toString(),
                    "Free some space, then try again."));
        }
    }

    /** Nothing is compressed: jars already are, and it keeps the zip the same everywhere. */
    private OperationResult<ServerFiles> writeZip(final ZipContent zipContent) throws IOException {
        Files.createDirectories(buildsFolder);
        // Not a temporary file: those are private, and the container's own user reads this one.
        final Path partialFile = buildsFolder.resolve(PARTIAL_FILE_NAME);
        try {
            final MessageDigest zipDigest = createSha1Digest();
            try (OutputStream fileStream = Files.newOutputStream(partialFile);
                    ZipOutputStream zipStream = new ZipOutputStream(
                            new BufferedOutputStream(new DigestOutputStream(fileStream, zipDigest), 1 << 16))) {
                zipStream.setLevel(Deflater.NO_COMPRESSION);
                zipContent.writeTo(zipStream);
            }
            final ServerFiles serverFiles = ServerFiles.createBuilt(
                    HexFormat.of().formatHex(zipDigest.digest()), Files.size(partialFile));
            final Path zipFile = findZip(serverFiles);
            Files.createDirectories(zipFile.getParent());
            Files.move(partialFile, zipFile, StandardCopyOption.REPLACE_EXISTING);
            return OperationResult.success(serverFiles);
        } finally {
            Files.deleteIfExists(partialFile);
        }
    }

    private static void writeFile(
            final ZipOutputStream zipStream, final String entryName, final SourceFile sourceFile) throws IOException {
        zipStream.putNextEntry(createEntry(
                entryName, sourceFile.mod().map(mod -> createModKey(mod.reference()))));
        final MessageDigest fileDigest = createSha1Digest();
        try (InputStream fileStream = Files.newInputStream(sourceFile.file())) {
            final byte[] buffer = new byte[1 << 16];
            int bytesRead;
            while ((bytesRead = fileStream.read(buffer)) != -1) {
                fileDigest.update(buffer, 0, bytesRead);
                zipStream.write(buffer, 0, bytesRead);
            }
        }
        zipStream.closeEntry();
        final String actualSha1 = HexFormat.of().formatHex(fileDigest.digest());
        sourceFile.mod()
                .filter(mod -> mod.sha1().isPresent() && !mod.sha1().get().equalsIgnoreCase(actualSha1))
                .ifPresent(mod -> {
                    throw new BuildStoppedException(createDamagedModError(
                            mod, "is not the file CurseForge installed",
                            sourceFile.file() + ": expected " + mod.sha1().get() + ", found " + actualSha1));
                });
    }

    private static ZipEntry createEntry(final String entryName, final Optional<String> modKey) {
        final ZipEntry entry = new ZipEntry(entryName);
        entry.setTimeLocal(ENTRY_TIME);
        // Says which mod a jar is once the instance is gone.
        modKey.ifPresent(entry::setComment);
        return entry;
    }

    /**
     * @param mod a mod
     * @return the comment its jar has in a zip built here
     */
    public static String createModKey(final ModReference mod) {
        return mod.projectId() + ":" + mod.fileId();
    }

    private static MessageDigest createSha1Digest() {
        try {
            return MessageDigest.getInstance("SHA-1");
        } catch (final NoSuchAlgorithmException unsupportedAlgorithm) {
            throw new IllegalStateException("SHA-1 is missing from this Java runtime", unsupportedAlgorithm);
        }
    }

    private static UserFacingError createDamagedModError(
            final InstalledMod mod, final String problem, final String technicalDetail) {
        return new UserFacingError(
                "The server files could not be built",
                mod.reference().displayName() + " " + problem + ".",
                technicalDetail,
                "In CurseForge, remove that mod and install it again, then try again here.");
    }

    private static UserFacingError createBuildError(final Exception buildException) {
        return new UserFacingError(
                "The server files could not be built",
                "ServerCraft could not copy the files from your CurseForge instance.",
                buildException.toString(),
                "Close Minecraft and CurseForge if they are busy with this pack, then try again.");
    }
}
