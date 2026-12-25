package io.github.lrobles917.servercraft.download;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;

import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonArray;
import io.github.lrobles917.servercraft.json.JsonNumber;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;
import io.github.lrobles917.servercraft.json.JsonValue;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.ServerFiles;

/**
 * Downloads the pack team's official server-files zip by numeric file ID and checks it
 * against the SHA-1 CurseForge records — the zip is what the generated compose mounts
 * as {@code GENERIC_PACK}. A cached download is verified against the pack's known
 * hash without any network round trip; only a missing or mismatching file is fetched
 * (or re-fetched).
 */
public final class CurseForgeFileService implements Service {

    /**
     * The CurseForge API's base URL.
     */
    public static final URI DEFAULT_API_BASE = URI.create("https://api.curseforge.com");

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    /** Server files can be 2 GB, which takes a slow connection more than an hour. */
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofHours(3);

    private final URI apiBaseUrl;
    private final String apiKey;
    /** Sends the API key, so it never follows a redirect to another host. */
    private final HttpClient apiClient;
    /** Sends no key. CurseForge's download addresses redirect to its file servers. */
    private final HttpClient downloadClient;

    /**
     * Talks to the real CurseForge API.
     *
     * @param apiKey the user's own CurseForge API key
     */
    public CurseForgeFileService(final String apiKey) {
        this(DEFAULT_API_BASE, apiKey);
    }

    /**
     * @param apiBaseUrl the API's base URL, injectable so tests can point at a fake
     * @param apiKey     the user's own CurseForge API key
     */
    public CurseForgeFileService(final URI apiBaseUrl, final String apiKey) {
        this.apiBaseUrl = Objects.requireNonNull(apiBaseUrl, "apiBaseUrl");
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
        this.apiClient = HttpClient.newBuilder()
                .connectTimeout(REQUEST_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.downloadClient = HttpClient.newBuilder()
                .connectTimeout(REQUEST_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * Makes sure the server-files zip is in the cache, verified: it is downloaded by its
     * numeric file ID unless a cached copy already matches its SHA-1.
     *
     * @param pack                the pack, carrying the zip's file ID and known
     *                            SHA-1 when ServerCraft has one
     * @param hostPaths           where this PC keeps the zip
     * @return the verified zip's path, or a readable error; never throws
     */
    public OperationResult<Path> ensureServerFilesZip(final PackDefinition pack, final HostPaths hostPaths) {
        Objects.requireNonNull(pack, "pack");
        final Path zipFile = Objects.requireNonNull(hostPaths, "hostPaths").getServerFilesZip(pack.serverFiles());
        if (pack.serverFiles().isBuiltHere()) {
            return checkBuiltZip(zipFile, pack.serverFiles());
        }
        if (Files.isRegularFile(zipFile) && pack.serverFiles().sha1().isPresent()) {
            return verifyExistingFile(zipFile, pack.serverFiles().sha1().get());
        }
        final OperationResult<FileDownload> downloadResult =
                fetchFileDownload(pack.packProjectId(), pack.serverFiles().fileId());
        if (downloadResult.isFailure()) {
            return OperationResult.failure(downloadResult.getError());
        }
        if (Files.isRegularFile(zipFile)) {
            return verifyExistingFile(zipFile, downloadResult.getValue().sha1());
        }
        return downloadZipFile(zipFile, downloadResult.getValue());
    }

    /** A zip ServerCraft built (#43) is only checked: nothing can download it again. */
    private static OperationResult<Path> checkBuiltZip(final Path zipFile, final ServerFiles serverFiles) {
        try {
            if (Files.isRegularFile(zipFile)
                    && serverFiles.sha1().filter(computeSha1(zipFile)::equalsIgnoreCase).isPresent()) {
                return OperationResult.success(zipFile);
            }
        } catch (final IOException unreadableZip) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(unreadableZip));
        }
        return OperationResult.failure(new UserFacingError(
                "The server files are missing or damaged",
                "The server files ServerCraft built for this server can't be used.",
                zipFile.toString(),
                ServerFiles.REBUILD_HINT));
    }

    /**
     * What the CurseForge API says about one file.
     *
     * @param sha1        the SHA-1 the API records for the file
     * @param downloadUrl where the file's bytes come from
     */
    public record FileDownload(String sha1, URI downloadUrl) {
    }

    /**
     * Asks the API for one file's hash and download URL. Never uses search — only the
     * by-ID endpoints this key may call.
     *
     * @param projectId the mod's or pack's numeric project ID
     * @param fileId    the numeric file ID
     * @return the file's SHA-1 and download URL, or a readable error
     */
    public OperationResult<FileDownload> fetchFileDownload(final int projectId, final int fileId) {
        final HttpRequest fileInfoRequest = HttpRequest.newBuilder()
                .uri(apiBaseUrl.resolve("/v1/mods/" + projectId + "/files/" + fileId))
                .timeout(REQUEST_TIMEOUT)
                .header("x-api-key", apiKey)
                .header("Accept", "application/json")
                .GET()
                .build();
        final HttpResponse<String> fileInfoResponse;
        try {
            fileInfoResponse = apiClient.send(fileInfoRequest, HttpResponse.BodyHandlers.ofString());
        } catch (final IOException connectionException) {
            return OperationResult.failure(unreachableError(connectionException));
        } catch (final InterruptedException interruptedRequest) {
            Thread.currentThread().interrupt();
            return OperationResult.failure(unreachableError(interruptedRequest));
        }
        return switch (fileInfoResponse.statusCode()) {
            case 200 -> parseFileDownload(fileInfoResponse.body(), projectId, fileId);
            case 403 -> OperationResult.failure(new UserFacingError(
                    "The CurseForge API key was refused",
                    "CurseForge answered 403 for the API key.",
                    "GET /v1/mods/" + projectId + "/files/" + fileId,
                    "Check the API key stored in the server's .env file."));
            case 404 -> OperationResult.failure(new UserFacingError(
                    "No such CurseForge file",
                    "CurseForge has no file " + fileId + " in project " + projectId + ".",
                    "GET /v1/mods/" + projectId + "/files/" + fileId,
                    "The pack may name an outdated file; update ServerCraft."));
            default -> OperationResult.failure(new UserFacingError(
                    "CurseForge could not be used",
                    "CurseForge answered HTTP " + fileInfoResponse.statusCode() + ".",
                    "GET /v1/mods/" + projectId + "/files/" + fileId,
                    "Try again in a moment; if it keeps happening, check status.curseforge.com."));
        };
    }

    private OperationResult<FileDownload> parseFileDownload(
            final String responseBody, final int projectId, final int fileId) {
        final JsonValue documentRoot;
        try {
            documentRoot = JsonParser.parse(responseBody);
        } catch (final JsonSyntaxException syntaxException) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(syntaxException));
        }
        if (!(documentRoot instanceof JsonObject rootObject)
                || !(rootObject.getValue("data").orElse(null) instanceof JsonObject dataObject)) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(
                    new JsonSyntaxException("the file answer is not a JSON object with data")));
        }
        String sha1 = null;
        if (dataObject.getValue("hashes").orElse(null) instanceof JsonArray hashArray) {
            for (final JsonValue hashValue : hashArray.values()) {
                if (hashValue instanceof JsonObject hashObject
                        && hashObject.getValue("algo").orElse(null) instanceof JsonNumber algoNumber
                        && algoNumber.intValue() == 1
                        && hashObject.getValue("value").orElse(null) instanceof JsonString valueString) {
                    sha1 = valueString.value();
                }
            }
        }
        if (sha1 == null) {
            return OperationResult.failure(new UserFacingError(
                    "No SHA-1 recorded",
                    "CurseForge records no SHA-1 for file " + fileId + ", so it cannot be verified.",
                    "",
                    "Try again later; the file's page may still be settling."));
        }
        if (!(dataObject.getValue("downloadUrl").orElse(null) instanceof JsonString urlString)) {
            return OperationResult.failure(new UserFacingError(
                    "No download URL recorded",
                    "CurseForge records no download URL for file " + fileId + ".",
                    "",
                    "The file may not be distributable; download it by hand into the cache folder."));
        }
        return OperationResult.success(new FileDownload(sha1, URI.create(urlString.value())));
    }

    private OperationResult<Path> verifyExistingFile(final Path zipFile, final String expectedSha1) {
        final String actualSha1;
        try {
            actualSha1 = computeSha1(zipFile);
        } catch (final IOException hashException) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(hashException));
        }
        if (!expectedSha1.equalsIgnoreCase(actualSha1)) {
            return OperationResult.failure(new UserFacingError(
                    "The cached server-files zip is corrupt",
                    "The cached download of the server-files zip does not match its recorded SHA-1.",
                    zipFile + ": expected " + expectedSha1 + ", found " + actualSha1,
                    "Delete the file so ServerCraft downloads it again."));
        }
        return OperationResult.success(zipFile);
    }

    private OperationResult<Path> downloadZipFile(final Path zipFile, final FileDownload download) {
        final Path partialFile = zipFile.resolveSibling(zipFile.getFileName() + ".part");
        try {
            Files.createDirectories(zipFile.getParent());
            final HttpRequest downloadRequest = HttpRequest.newBuilder()
                    .uri(download.downloadUrl())
                    .timeout(DOWNLOAD_TIMEOUT)
                    .GET()
                    .build();
            final HttpResponse<Path> downloadResponse =
                    downloadClient.send(downloadRequest, HttpResponse.BodyHandlers.ofFile(partialFile));
            if (downloadResponse.statusCode() != 200) {
                Files.deleteIfExists(partialFile);
                return OperationResult.failure(new UserFacingError(
                        "The server-files zip could not be downloaded",
                        "The file host answered HTTP " + downloadResponse.statusCode() + ".",
                        download.downloadUrl().toString(),
                        "Try again in a moment."));
            }
            final String actualSha1 = computeSha1(partialFile);
            if (!download.sha1().equalsIgnoreCase(actualSha1)) {
                Files.deleteIfExists(partialFile);
                return OperationResult.failure(new UserFacingError(
                        "The server-files zip did not arrive intact",
                        "The downloaded file does not match the SHA-1 CurseForge records.",
                        download.downloadUrl() + ": expected " + download.sha1() + ", found " + actualSha1,
                        "Try again; a flaky connection can corrupt a large download."));
            }
            Files.move(partialFile, zipFile, StandardCopyOption.REPLACE_EXISTING);
            return OperationResult.success(zipFile);
        } catch (final IOException downloadException) {
            return cleanupAndWrap(partialFile, downloadException);
        } catch (final InterruptedException interruptedDownload) {
            Thread.currentThread().interrupt();
            return cleanupAndWrap(partialFile, interruptedDownload);
        }
    }

    private static OperationResult<Path> cleanupAndWrap(
            final Path partialFile, final Exception failure) {
        try {
            Files.deleteIfExists(partialFile);
        } catch (final IOException cleanupFailure) {
            // The original failure is the one to report; the leftover .part is harmless.
        }
        return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(failure));
    }

    private static UserFacingError unreachableError(final Exception connectionException) {
        return new UserFacingError(
                "CurseForge could not be reached",
                "ServerCraft could not talk to the CurseForge API.",
                connectionException.toString(),
                "Check the internet connection, then try again.");
    }

    /**
     * @param file the file to hash
     * @return its SHA-1 in lowercase hex
     * @throws IOException if the file can't be read
     */
    public static String computeSha1(final Path file)
            throws IOException {
        final MessageDigest sha1Digest;
        try {
            sha1Digest = MessageDigest.getInstance("SHA-1");
        } catch (final NoSuchAlgorithmException unsupportedAlgorithm) {
            throw new IllegalStateException("SHA-1 is missing from this Java runtime", unsupportedAlgorithm);
        }
        try (java.io.InputStream fileStream = Files.newInputStream(file)) {
            final byte[] buffer = new byte[64 * 1024];
            int bytesRead;
            while ((bytesRead = fileStream.read(buffer)) != -1) {
                sha1Digest.update(buffer, 0, bytesRead);
            }
        }
        return HexFormat.of().formatHex(sha1Digest.digest());
    }
}
