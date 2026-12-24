package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.download.CurseForgeFileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ServerFilesUnpackService}: the pack is in the data folder, with the image's own
 * records, before the container starts, and nothing the pack doesn't own is touched.
 */
class ServerFilesUnpackServiceTest {

    @TempDir
    Path temporaryFolder;

    private Path dataFolder;
    private final List<String> progressLines = new ArrayList<>();

    @BeforeEach
    void chooseDataFolder() {
        dataFolder = temporaryFolder.resolve("server").resolve("data");
    }

    private Path writeZip(final String zipName, final Map<String, String> contentByPath) throws IOException {
        final Path zipFile = temporaryFolder.resolve(zipName);
        try (OutputStream fileStream = Files.newOutputStream(zipFile);
                ZipOutputStream zipStream = new ZipOutputStream(fileStream, StandardCharsets.UTF_8)) {
            for (final Map.Entry<String, String> file : contentByPath.entrySet()) {
                zipStream.putNextEntry(new ZipEntry(file.getKey()));
                zipStream.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zipStream.closeEntry();
            }
        }
        return zipFile;
    }

    private Path writeFirstPack() throws IOException {
        final Map<String, String> contentByPath = new LinkedHashMap<>();
        contentByPath.put("manifest.json", "{}");
        contentByPath.put("config/voicechat/voicechat-server.properties", "voice_host=\n");
        contentByPath.put("config/old/settings.toml", "old");
        contentByPath.put("mods/vault-1.jar", "vault 1");
        return writeZip("pack-1.zip", contentByPath);
    }

    private OperationResult<ServerFilesUnpackOutcome> unpack(final Path zipFile) {
        return new ServerFilesUnpackService(new HostPaths(dataFolder.getParent(), temporaryFolder, dataFolder))
                .unpackServerFiles(zipFile, progressLines::add);
    }

    private void assertOutcome(
            final ServerFilesUnpackOutcome expectedOutcome,
            final OperationResult<ServerFilesUnpackOutcome> result) {
        assertTrue(result.isSuccess(), () -> result.isFailure() ? result.getError().toString() : "");
        assertEquals(expectedOutcome, result.getValue());
    }

    private String readData(final String relativePath) throws IOException {
        return Files.readString(dataFolder.resolve(relativePath));
    }

    private void writeData(final String relativePath, final String content) throws IOException {
        Files.createDirectories(dataFolder.resolve(relativePath).getParent());
        Files.writeString(dataFolder.resolve(relativePath), content);
    }

    @Test
    void aFirstStartUnpacksThePackAndLeavesTheImagesOwnRecords() throws IOException {
        final Path zipFile = writeFirstPack();

        assertOutcome(ServerFilesUnpackOutcome.UNPACKED, unpack(zipFile));

        assertEquals("vault 1", readData("mods/vault-1.jar"));
        assertEquals("""
                manifest.json
                config/voicechat/voicechat-server.properties
                config/old/settings.toml
                mods/vault-1.jar
                """, readData("manifest.txt"));
        assertEquals(CurseForgeFileService.computeSha1(zipFile) + "  /packs/server-files.zip\n",
                readData(".generic_pack.sum"));
        assertEquals("Unpacking the server files: 100%", progressLines.getLast());
    }

    @Test
    void anUnpackedPackIsLeftAlone() throws IOException {
        final Path zipFile = writeFirstPack();
        unpack(zipFile);
        writeData("config/old/settings.toml", "changed by the owner");
        progressLines.clear();

        assertOutcome(ServerFilesUnpackOutcome.ALREADY_UNPACKED, unpack(zipFile));

        assertEquals("changed by the owner", readData("config/old/settings.toml"));
        assertEquals(List.of(), progressLines);
    }

    @Test
    void anUnpackThatWasCutShortIsDoneAgain() throws IOException {
        final Path zipFile = writeFirstPack();
        unpack(zipFile);
        Files.delete(dataFolder.resolve(".generic_pack.sum"));
        writeData("mods/vault-1.jar", "vau");
        writeData(".tmp/generic_pack_base/mods/vault-1.jar", "the image's half-finished copy");

        assertOutcome(ServerFilesUnpackOutcome.UNPACKED, unpack(zipFile));

        assertEquals("vault 1", readData("mods/vault-1.jar"));
        assertFalse(Files.exists(dataFolder.resolve(".tmp/generic_pack_base")));
        assertTrue(Files.exists(dataFolder.resolve(".generic_pack.sum")));
    }

    @Test
    void aNewPackVersionRemovesTheOldPacksFilesAndNothingElse() throws IOException {
        unpack(writeFirstPack());
        writeData("world/level.dat", "the world");
        writeData("server.properties", "motd=ours");
        writeData("mods/added-by-id.jar", "Carry On");
        final Path newZip = writeZip("pack-2.zip", Map.of("mods/vault-2.jar", "vault 2"));

        assertOutcome(ServerFilesUnpackOutcome.UNPACKED, unpack(newZip));

        assertEquals("vault 2", readData("mods/vault-2.jar"));
        assertFalse(Files.exists(dataFolder.resolve("mods/vault-1.jar")));
        assertFalse(Files.exists(dataFolder.resolve("config")), "emptied folders go too");
        assertEquals("Carry On", readData("mods/added-by-id.jar"));
        assertEquals("the world", readData("world/level.dat"));
        assertEquals("motd=ours", readData("server.properties"));
        assertEquals("mods/vault-2.jar\n", readData("manifest.txt"));
    }

    @Test
    void aFolderAroundTheWholePackIsDropped() throws IOException {
        final Map<String, String> contentByPath = new LinkedHashMap<>();
        contentByPath.put("readme.txt", "outside the pack");
        contentByPath.put("Server Files/eula.txt", "eula=false");
        contentByPath.put("Server Files/mods/vault-1.jar", "vault 1");

        assertOutcome(ServerFilesUnpackOutcome.UNPACKED, unpack(writeZip("wrapped.zip", contentByPath)));

        assertEquals("vault 1", readData("mods/vault-1.jar"));
        assertEquals("mods/vault-1.jar\n", readData("manifest.txt"));
        assertFalse(Files.exists(dataFolder.resolve("eula.txt")), "the image writes its own");
    }

    @Test
    void aZipThatPointsOutsideTheDataFolderIsRefusedBeforeWritingAnything() throws IOException {
        final Map<String, String> contentByPath = new LinkedHashMap<>();
        contentByPath.put("mods/vault-1.jar", "vault 1");
        contentByPath.put("mods/../../../escaped.txt", "escaped");

        final OperationResult<ServerFilesUnpackOutcome> result = unpack(writeZip("unsafe.zip", contentByPath));

        assertTrue(result.isFailure());
        assertFalse(Files.exists(temporaryFolder.resolve("escaped.txt")));
        assertFalse(Files.exists(dataFolder.resolve("mods")));
    }

    @Test
    void aManifestThatPointsOutsideTheDataFolderDeletesNothingThere() throws IOException {
        final Path outsideFile = Files.writeString(temporaryFolder.resolve("outside.txt"), "keep me");
        writeData("manifest.txt", "../../outside.txt\n" + outsideFile + "\n");

        assertOutcome(ServerFilesUnpackOutcome.UNPACKED, unpack(writeFirstPack()));

        assertEquals("keep me", Files.readString(outsideFile));
    }

    @Test
    void aFolderLinkedOutsideTheDataFolderIsLeftToTheContainer() throws IOException {
        final Path outsideFolder = Files.createDirectories(temporaryFolder.resolve("outside"));
        Files.createDirectories(dataFolder);
        try {
            Files.createSymbolicLink(dataFolder.resolve("mods"), outsideFolder);
        } catch (final IOException | UnsupportedOperationException linksNotAllowed) {
            assumeTrue(false, "this account can't create links: " + linksNotAllowed);
        }

        assertOutcome(ServerFilesUnpackOutcome.LEFT_TO_CONTAINER, unpack(writeFirstPack()));

        try (var outsideFiles = Files.list(outsideFolder)) {
            assertEquals(List.of(), outsideFiles.toList());
        }
        assertFalse(Files.exists(dataFolder.resolve(".generic_pack.sum")));
    }

    @Test
    void aDataFolderOwnedByTheContainerIsLeftToTheContainer() throws IOException {
        assumeTrue(Files.getFileStore(temporaryFolder).supportsFileAttributeView("posix"));
        Files.createDirectories(dataFolder);
        Files.setPosixFilePermissions(dataFolder, PosixFilePermissions.fromString("r-xr-xr-x"));
        try {
            assumeFalse(Files.isWritable(dataFolder), "running as root");

            assertOutcome(ServerFilesUnpackOutcome.LEFT_TO_CONTAINER, unpack(writeFirstPack()));
        } finally {
            Files.setPosixFilePermissions(dataFolder, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
    }

    @Test
    void aBrokenZipIsAReadableError() throws IOException {
        final Path brokenZip = Files.writeString(temporaryFolder.resolve("broken.zip"), "not a zip");

        final OperationResult<ServerFilesUnpackOutcome> result = unpack(brokenZip);

        assertTrue(result.isFailure());
        assertTrue(result.getError().getTechnicalDetail().contains("broken.zip"));
    }
}
