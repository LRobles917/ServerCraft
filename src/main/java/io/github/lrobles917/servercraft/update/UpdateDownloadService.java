package io.github.lrobles917.servercraft.update;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Downloads an update's installer into the cache folder and only hands it over when its
 * SHA-256 is the one GitHub recorded. An unfinished or wrong file is deleted.
 */
public final class UpdateDownloadService implements Service {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration PROGRESS_INTERVAL = Duration.ofMillis(250);
    private static final Duration DEFAULT_STALL_LIMIT = Duration.ofSeconds(60);

    private final UpdateSource updateSource;
    private final Path updatesDirectory;
    private final Duration stallLimit;
    private final HttpClient httpClient;

    /**
     * @param updateSource     where releases are published
     * @param updatesDirectory where installers are kept until they are installed
     */
    public UpdateDownloadService(final UpdateSource updateSource, final Path updatesDirectory) {
        this(updateSource, updatesDirectory, DEFAULT_STALL_LIMIT);
    }

    /**
     * @param updateSource     where releases are published
     * @param updatesDirectory where installers are kept until they are installed
     * @param stallLimit       how long a download may receive nothing, injected for tests
     */
    UpdateDownloadService(
            final UpdateSource updateSource, final Path updatesDirectory, final Duration stallLimit) {
        this.updateSource = Objects.requireNonNull(updateSource, "updateSource");
        this.updatesDirectory = Objects.requireNonNull(updatesDirectory, "updatesDirectory");
        this.stallLimit = Objects.requireNonNull(stallLimit, "stallLimit");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * @param version          the new version
     * @param installer        its installer for this computer
     * @param progressListener receives how much has arrived, from 0 to 1, on this thread
     * @param isCancelled      asked regularly; true stops the download
     * @return the verified installer, or a readable error; never throws
     */
    public OperationResult<Path> downloadInstaller(
            final AppVersion version,
            final ReleaseFile installer,
            final DoubleConsumer progressListener,
            final BooleanSupplier isCancelled) {
        final Path installerFile = updatesDirectory.resolve(installer.fileName());
        final Path partialFile = updatesDirectory.resolve(installer.fileName() + ".part");
        try {
            Files.createDirectories(updatesDirectory);
            if (Files.isRegularFile(installerFile) && computeSha256(installerFile).equals(installer.sha256())) {
                progressListener.accept(1);
                return OperationResult.success(installerFile);
            }
            deleteOtherDownloads();
            final HttpRequest downloadRequest = HttpRequest
                    .newBuilder(updateSource.getDownloadUrl(version, installer.fileName()))
                    .header("User-Agent", "ServerCraft")
                    .GET()
                    .build();
            final CompletableFuture<HttpResponse<Path>> download =
                    httpClient.sendAsync(downloadRequest, HttpResponse.BodyHandlers.ofFile(partialFile));
            final int statusCode;
            try {
                statusCode = waitForDownload(
                        download, partialFile, installer.sizeBytes(), progressListener, isCancelled);
            } finally {
                download.cancel(true);
            }
            if (statusCode != 200) {
                return discard(partialFile, "GitHub answered HTTP " + statusCode + ".");
            }
            final String actualSha256 = computeSha256(partialFile);
            if (!actualSha256.equals(installer.sha256())) {
                return discard(partialFile,
                        "expected SHA-256 " + installer.sha256() + ", found " + actualSha256);
            }
            Files.move(partialFile, installerFile, StandardCopyOption.REPLACE_EXISTING);
            return OperationResult.success(installerFile);
        } catch (final InterruptedException interruptedDownload) {
            Thread.currentThread().interrupt();
            return discard(partialFile, interruptedDownload.toString());
        } catch (final ExecutionException failedDownload) {
            return discard(partialFile, String.valueOf(failedDownload.getCause()));
        } catch (final IOException | SecurityException fileException) {
            return discard(partialFile, fileException.toString());
        }
    }

    /**
     * Java's HTTP client has no limit for a download that stops halfway, so the file's
     * growth is watched instead; that also gives the progress.
     */
    private int waitForDownload(
            final CompletableFuture<HttpResponse<Path>> download,
            final Path partialFile,
            final long expectedBytes,
            final DoubleConsumer progressListener,
            final BooleanSupplier isCancelled)
            throws InterruptedException, ExecutionException, IOException {
        long previousBytes = 0;
        long lastGrowthNanoseconds = System.nanoTime();
        while (true) {
            try {
                return download.get(PROGRESS_INTERVAL.toMillis(), TimeUnit.MILLISECONDS).statusCode();
            } catch (final TimeoutException stillDownloading) {
                final long receivedBytes = Files.exists(partialFile) ? Files.size(partialFile) : 0;
                if (isCancelled.getAsBoolean()) {
                    throw new IOException("the download was cancelled");
                }
                if (receivedBytes > expectedBytes) {
                    throw new IOException("the download is larger than the " + expectedBytes + " bytes published");
                }
                if (receivedBytes > previousBytes) {
                    previousBytes = receivedBytes;
                    lastGrowthNanoseconds = System.nanoTime();
                } else if (System.nanoTime() - lastGrowthNanoseconds > stallLimit.toNanos()) {
                    throw new IOException("nothing arrived for " + stallLimit.toSeconds() + " seconds");
                }
                progressListener.accept(expectedBytes <= 0 ? 0 : (double) receivedBytes / expectedBytes);
            }
        }
    }

    /**
     * Installers are about 30 MB each, so only the newest one is kept.
     */
    private void deleteOtherDownloads() throws IOException {
        final List<Path> earlierDownloads;
        try (Stream<Path> updateFiles = Files.list(updatesDirectory)) {
            earlierDownloads = updateFiles
                    .filter(updateFile -> updateFile.getFileName().toString().startsWith("ServerCraft-"))
                    .toList();
        }
        for (final Path earlierDownload : earlierDownloads) {
            Files.deleteIfExists(earlierDownload);
        }
    }

    private static OperationResult<Path> discard(final Path partialFile, final String technicalDetail) {
        try {
            Files.deleteIfExists(partialFile);
        } catch (final IOException | SecurityException undeletableFile) {
            // The next download overwrites it.
        }
        return OperationResult.failure(new UserFacingError(
                "The update could not be downloaded",
                "The download didn't finish or didn't match what was published, so nothing was changed.",
                technicalDetail,
                "Check the internet connection and the free disk space, then try again."));
    }

    private static String computeSha256(final Path file) throws IOException {
        final MessageDigest sha256Digest;
        try {
            sha256Digest = MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException unsupportedAlgorithm) {
            throw new IllegalStateException("SHA-256 is missing from this Java runtime", unsupportedAlgorithm);
        }
        try (InputStream fileStream = Files.newInputStream(file)) {
            final byte[] buffer = new byte[64 * 1024];
            int bytesRead;
            while ((bytesRead = fileStream.read(buffer)) != -1) {
                sha256Digest.update(buffer, 0, bytesRead);
            }
        }
        return HexFormat.of().formatHex(sha256Digest.digest());
    }
}
