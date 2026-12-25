package io.github.lrobles917.servercraft.download;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicReference;

import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.pack.BuiltInPackSource;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.ServerFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link CurseForgeFileService} against a fake CurseForge: downloads by numeric ID with
 * the API key as a header, verifies the SHA-1, refuses a mismatch, and never re-fetches
 * a cached file that already matches.
 */
class CurseForgeFileServiceTest {

    private static final byte[] ZIP_BYTES =
            "a small stand-in for a 297 MB server-files zip".getBytes(StandardCharsets.UTF_8);

    private static HostPaths pathsAt(final Path directory) {
        return new HostPaths(directory, directory, directory.resolve("world"));
    }

    @Test
    void downloadsTheZipByNumericIdAndVerifiesItsSha1(@TempDir final Path cacheDirectory)
            throws Exception {
        final AtomicReference<FakeHttpServer> serverReference = new AtomicReference<>();
        try (FakeHttpServer server = new FakeHttpServer(
                request -> respondAsCurseForge(request, serverReference, sha1Hex(ZIP_BYTES)))) {
            serverReference.set(server);
            final CurseForgeFileService service =
                    new CurseForgeFileService(server.getBaseUri(), "test-key");

            final OperationResult<Path> zipResult = service.ensureServerFilesZip(
                    packWithoutKnownSha1(), pathsAt(cacheDirectory));

            assertTrue(zipResult.isSuccess(), () -> describeFailure(zipResult));
            final Path zipFile = zipResult.getValue();
            assertArrayEquals(ZIP_BYTES, Files.readAllBytes(zipFile));
            final List<FakeHttpServer.RecordedRequest> requests = server.getRecordedRequests();
            assertEquals(2, requests.size());
            assertEquals("/v1/mods/1503412/files/10203038", requests.getFirst().path());
            assertEquals("test-key", requests.getFirst().apiKey());
            assertEquals("/downloads/server-files.zip", requests.get(1).path());
            assertFalse(Files.exists(zipFile.resolveSibling(zipFile.getFileName() + ".part")));
        }
    }

    @Test
    void theDownloadFollowsARedirectWithoutTheApiKey(@TempDir final Path cacheDirectory) throws Exception {
        final String movedPath = "/moved/server-files.zip";
        final AtomicReference<FakeHttpServer> serverReference = new AtomicReference<>();
        try (FakeHttpServer server = new FakeHttpServer(request -> switch (request.path()) {
            case "/downloads/server-files.zip" -> FakeHttpServer.Response.createRedirect(movedPath);
            case movedPath -> new FakeHttpServer.Response(200, "application/zip", ZIP_BYTES);
            default -> respondAsCurseForge(request, serverReference, sha1Hex(ZIP_BYTES));
        })) {
            serverReference.set(server);

            final OperationResult<Path> zipResult = new CurseForgeFileService(server.getBaseUri(), "test-key")
                    .ensureServerFilesZip(packWithoutKnownSha1(), pathsAt(cacheDirectory));

            assertTrue(zipResult.isSuccess(), () -> describeFailure(zipResult));
            assertArrayEquals(ZIP_BYTES, Files.readAllBytes(zipResult.getValue()));
            final List<FakeHttpServer.RecordedRequest> requests = server.getRecordedRequests();
            assertEquals(movedPath, requests.getLast().path());
            assertNull(requests.getLast().apiKey(), "the file host must never see the key");
        }
    }

    @Test
    void aCachedZipWithThePacksSha1IsNotRefetched(@TempDir final Path cacheDirectory)
            throws Exception {
        final Path zipFile = cacheDirectory.resolve("downloads/10203038/server-files.zip");
        Files.createDirectories(zipFile.getParent());
        Files.write(zipFile, ZIP_BYTES);
        final AtomicReference<FakeHttpServer> serverReference = new AtomicReference<>();
        try (FakeHttpServer server = new FakeHttpServer(
                request -> respondAsCurseForge(request, serverReference, sha1Hex(ZIP_BYTES)))) {
            serverReference.set(server);
            final CurseForgeFileService service =
                    new CurseForgeFileService(server.getBaseUri(), "test-key");

            final OperationResult<Path> zipResult = service.ensureServerFilesZip(
                    packWithKnownSha1(sha1Hex(ZIP_BYTES)), pathsAt(cacheDirectory));

            assertTrue(zipResult.isSuccess(), () -> describeFailure(zipResult));
            assertEquals(zipFile, zipResult.getValue());
            assertEquals(List.of(), server.getRecordedRequests());
        }
    }

    @Test
    void aCorruptCachedZipIsAReadableError(@TempDir final Path cacheDirectory) throws Exception {
        final Path zipFile = cacheDirectory.resolve("downloads/10203038/server-files.zip");
        Files.createDirectories(zipFile.getParent());
        Files.write(zipFile, "corrupted bytes".getBytes(StandardCharsets.UTF_8));
        final CurseForgeFileService service = new CurseForgeFileService(
                URI.create("http://127.0.0.1:1"), "test-key");

        final OperationResult<Path> zipResult = service.ensureServerFilesZip(
                packWithKnownSha1(sha1Hex(ZIP_BYTES)), pathsAt(cacheDirectory));

        assertTrue(zipResult.isFailure());
        assertEquals("The cached server-files zip is corrupt", zipResult.getError().getErrorTitle());
    }

    @Test
    void aShaMismatchDuringDownloadLeavesNoFile(@TempDir final Path cacheDirectory)
            throws Exception {
        final AtomicReference<FakeHttpServer> serverReference = new AtomicReference<>();
        try (FakeHttpServer server = new FakeHttpServer(
                request -> respondAsCurseForge(request, serverReference, "0000000000000000000000000000000000000000"))) {
            serverReference.set(server);
            final CurseForgeFileService service =
                    new CurseForgeFileService(server.getBaseUri(), "test-key");

            final OperationResult<Path> zipResult = service.ensureServerFilesZip(
                    packWithoutKnownSha1(), pathsAt(cacheDirectory));

            assertTrue(zipResult.isFailure());
            assertEquals("The server-files zip did not arrive intact",
                    zipResult.getError().getErrorTitle());
            assertFalse(Files.exists(
                    cacheDirectory.resolve("downloads/10203038/server-files.zip")),
                    "a failed download must not leave a file behind");
            assertFalse(Files.exists(
                    cacheDirectory.resolve("downloads/10203038/server-files.zip.part")));
        }
    }

    @Test
    void aRefusedApiKeyIsAReadableError(@TempDir final Path cacheDirectory) throws Exception {
        try (FakeHttpServer server = new FakeHttpServer(request -> new FakeHttpServer.Response(
                403, "application/json", "{}".getBytes(StandardCharsets.UTF_8)))) {
            final CurseForgeFileService service =
                    new CurseForgeFileService(server.getBaseUri(), "a-bad-key");

            final OperationResult<Path> zipResult = service.ensureServerFilesZip(
                    packWithoutKnownSha1(), pathsAt(cacheDirectory));

            assertTrue(zipResult.isFailure());
            assertEquals("The CurseForge API key was refused", zipResult.getError().getErrorTitle());
            assertEquals(1, server.getRecordedRequests().size());
        }
    }

    private static FakeHttpServer.Response respondAsCurseForge(
            final FakeHttpServer.RecordedRequest request,
            final AtomicReference<FakeHttpServer> serverReference,
            final String sha1) {
        if (request.path().equals("/v1/mods/1503412/files/10203038")) {
            final String fileJson = "{\"data\":{\"hashes\":[{\"algo\":2,\"value\":\"md5\"},"
                    + "{\"algo\":1,\"value\":\"" + sha1 + "\"}],"
                    + "\"downloadUrl\":\"" + serverReference.get().getBaseUri()
                    + "/downloads/server-files.zip\","
                    + "\"fileName\":\"server-files.zip\"}}";
            return new FakeHttpServer.Response(200, "application/json",
                    fileJson.getBytes(StandardCharsets.UTF_8));
        }
        if (request.path().equals("/downloads/server-files.zip")) {
            return new FakeHttpServer.Response(200, "application/zip", ZIP_BYTES);
        }
        return new FakeHttpServer.Response(404, "text/plain",
                "not found".getBytes(StandardCharsets.UTF_8));
    }

    private static PackDefinition packWithoutKnownSha1() {
        return packWithServerFiles(ServerFiles.createFromFileId(10203038));
    }

    private static PackDefinition packWithKnownSha1(final String sha1) {
        return packWithServerFiles(new ServerFiles(10203038, Optional.of(sha1), OptionalLong.empty()));
    }

    private static PackDefinition packWithServerFiles(final ServerFiles serverFiles) {
        final PackDefinition pack = BuiltInPackSource.getPackDefinition();
        return new PackDefinition(
                pack.packProjectId(), pack.packFileId(), serverFiles, pack.packName(), pack.packVersion(),
                pack.minecraftVersion(), pack.modLoader(), pack.modLoaderVersion(), pack.javaVersion(),
                pack.bothSidesMods(), pack.ownWorldTypes(), pack.memoryGuidance(), pack.hasVoiceChat());
    }

    private static String sha1Hex(final byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (final java.security.NoSuchAlgorithmException unsupportedAlgorithm) {
            throw new IllegalStateException("SHA-1 is missing from this Java runtime", unsupportedAlgorithm);
        }
    }

    private static String describeFailure(final OperationResult<Path> zipResult) {
        return zipResult.isFailure() ? zipResult.getError().toString() : "unexpected success";
    }

    @Test
    void aZipBuiltHereIsCheckedAndNeverDownloaded(@TempDir final Path directory) throws Exception {
        // An address nothing listens at: any request would fail differently.
        final CurseForgeFileService service = new CurseForgeFileService(URI.create("http://127.0.0.1:1"), "test-key");
        final ServerFiles builtFiles = ServerFiles.createBuilt(sha1Hex(ZIP_BYTES), ZIP_BYTES.length);
        final PackDefinition pack = BuiltInPackSource.getPackDefinition().withServerFiles(builtFiles);

        assertEquals("The server files are missing or damaged",
                service.ensureServerFilesZip(pack, pathsAt(directory)).getError().getErrorTitle());

        final Path zipFile = pathsAt(directory).getServerFilesZip(builtFiles);
        Files.createDirectories(zipFile.getParent());
        Files.write(zipFile, ZIP_BYTES);
        assertEquals(zipFile, service.ensureServerFilesZip(pack, pathsAt(directory)).getValue());

        Files.writeString(zipFile, "damaged");
        assertTrue(service.ensureServerFilesZip(pack, pathsAt(directory)).isFailure());
    }
}
