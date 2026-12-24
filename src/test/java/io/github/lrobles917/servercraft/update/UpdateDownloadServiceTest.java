package io.github.lrobles917.servercraft.update;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.download.FakeHttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link UpdateDownloadService} against a fake GitHub: only the exact published file is
 * handed over, and anything else leaves nothing behind.
 */
class UpdateDownloadServiceTest {

    private static final AppVersion VERSION = AppVersion.parse("1.10.0").orElseThrow();
    private static final String FILE_NAME = "ServerCraft-1.10.0-windows-x64.msi";
    private static final byte[] INSTALLER_BYTES = "a stand-in for an installer".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path cacheDirectory;

    private Path getUpdatesDirectory() {
        return cacheDirectory.resolve("updates");
    }

    private static ReleaseFile publishedFile() throws Exception {
        return new ReleaseFile(FILE_NAME, HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(INSTALLER_BYTES)), INSTALLER_BYTES.length);
    }

    private OperationResult<Path> download(final FakeHttpServer server) throws Exception {
        return new UpdateDownloadService(
                new UpdateSource(server.getBaseUri(), server.getBaseUri()), getUpdatesDirectory(), Duration.ofMillis(600))
                .downloadInstaller(VERSION, publishedFile(), ignoredProgress -> { }, () -> false);
    }

    private static FakeHttpServer serverSending(final int statusCode, final byte[] body) throws IOException {
        return new FakeHttpServer(request ->
                new FakeHttpServer.Response(statusCode, "application/octet-stream", body));
    }

    private List<String> listDownloads() throws IOException {
        try (Stream<Path> files = Files.list(getUpdatesDirectory())) {
            return files.map(file -> file.getFileName().toString()).toList();
        }
    }

    @Test
    void theInstallerComesFromTheReleaseAndFollowsGitHubsRedirect() throws Exception {
        try (FakeHttpServer server = new FakeHttpServer(request -> request.path().startsWith("/storage/")
                ? new FakeHttpServer.Response(200, "application/octet-stream", INSTALLER_BYTES)
                : FakeHttpServer.Response.createRedirect("/storage/file"))) {
            final OperationResult<Path> downloadResult = download(server);

            assertArrayEquals(INSTALLER_BYTES, Files.readAllBytes(downloadResult.getValue()));
            assertEquals("/LRobles917/ServerCraft/releases/download/v1.10.0/" + FILE_NAME,
                    server.getRecordedRequests().getFirst().path());
            assertEquals(List.of(FILE_NAME), listDownloads());
        }
    }

    @Test
    void aVerifiedDownloadIsUsedAgainAndAnOlderOneIsRemoved() throws Exception {
        Files.createDirectories(getUpdatesDirectory());
        Files.writeString(getUpdatesDirectory().resolve("ServerCraft-1.9.5-windows-x64.msi"), "older");
        try (FakeHttpServer server = serverSending(200, INSTALLER_BYTES)) {
            assertTrue(download(server).isSuccess());
            assertTrue(download(server).isSuccess());

            assertEquals(1, server.getRecordedRequests().size());
            assertEquals(List.of(FILE_NAME), listDownloads());
        }
    }

    @Test
    void aWrongFileIsRefusedAndDeleted() throws Exception {
        final byte[] tamperedBytes = INSTALLER_BYTES.clone();
        tamperedBytes[0]++;
        try (FakeHttpServer server = serverSending(200, tamperedBytes)) {
            final OperationResult<Path> downloadResult = download(server);

            assertTrue(downloadResult.isFailure());
            assertTrue(downloadResult.getError().getTechnicalDetail().contains("expected SHA-256"));
            assertEquals(List.of(), listDownloads());
        }
    }

    @Test
    void anErrorAnswerIsRefusedAndDeleted() throws Exception {
        try (FakeHttpServer server = serverSending(404, "Not Found".getBytes(StandardCharsets.UTF_8))) {
            assertTrue(download(server).isFailure());
            assertEquals(List.of(), listDownloads());
        }
    }

    @Test
    void aDownloadThatStopsArrivingIsGivenUp() throws Exception {
        final CountDownLatch testFinished = new CountDownLatch(1);
        try (FakeHttpServer server = new FakeHttpServer(request -> {
            waitFor(testFinished);
            return new FakeHttpServer.Response(200, "application/octet-stream", INSTALLER_BYTES);
        })) {
            final OperationResult<Path> downloadResult = download(server);

            assertTrue(downloadResult.isFailure());
            assertTrue(downloadResult.getError().getTechnicalDetail().contains("nothing arrived"));
        } finally {
            testFinished.countDown();
        }
    }

    @Test
    void cancellingStopsTheDownload() throws Exception {
        final CountDownLatch testFinished = new CountDownLatch(1);
        try (FakeHttpServer server = new FakeHttpServer(request -> {
            waitFor(testFinished);
            return new FakeHttpServer.Response(200, "application/octet-stream", INSTALLER_BYTES);
        })) {
            final OperationResult<Path> downloadResult = new UpdateDownloadService(
                    new UpdateSource(server.getBaseUri(), server.getBaseUri()), getUpdatesDirectory())
                    .downloadInstaller(VERSION, publishedFile(), ignoredProgress -> { }, () -> true);

            assertTrue(downloadResult.isFailure());
            assertEquals(List.of(), listDownloads());
        } finally {
            testFinished.countDown();
        }
    }

    private static void waitFor(final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException interruptedWait) {
            Thread.currentThread().interrupt();
        }
    }
}
