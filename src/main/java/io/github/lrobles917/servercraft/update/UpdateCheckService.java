package io.github.lrobles917.servercraft.update;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonArray;
import io.github.lrobles917.servercraft.json.JsonBoolean;
import io.github.lrobles917.servercraft.json.JsonNumber;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;
import io.github.lrobles917.servercraft.json.JsonValue;

/**
 * Asks GitHub for the latest release and says whether it is newer than the running
 * version. The request names the app and nothing about the user or their server; GitHub
 * sees the computer's IP address, as any website does.
 */
public final class UpdateCheckService implements Service {

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(15);
    private static final int HTTP_NOT_FOUND = 404;
    private static final Pattern SHA256_DIGEST = Pattern.compile("sha256:([0-9a-f]{64})");

    private final UpdateSource updateSource;
    private final Duration requestTimeout;
    private final HttpClient httpClient;

    /**
     * @param updateSource where releases are published
     */
    public UpdateCheckService(final UpdateSource updateSource) {
        this(updateSource, DEFAULT_TIMEOUT);
    }

    /**
     * @param updateSource   where releases are published
     * @param requestTimeout how long GitHub may take to answer, injected for tests
     */
    UpdateCheckService(final UpdateSource updateSource, final Duration requestTimeout) {
        this.updateSource = Objects.requireNonNull(updateSource, "updateSource");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(requestTimeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * @param currentVersion the running version
     * @param installMethod  how this copy was installed, which picks the installer
     * @return the newer release, empty when there is none, or a readable error; never throws
     */
    public OperationResult<Optional<AvailableUpdate>> findUpdate(
            final AppVersion currentVersion, final InstallMethod installMethod) {
        Objects.requireNonNull(currentVersion, "currentVersion");
        Objects.requireNonNull(installMethod, "installMethod");
        final HttpRequest latestReleaseRequest = HttpRequest.newBuilder(updateSource.getLatestReleaseUrl())
                .timeout(requestTimeout)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ServerCraft")
                .GET()
                .build();
        final HttpResponse<String> response;
        try {
            response = httpClient.send(latestReleaseRequest, HttpResponse.BodyHandlers.ofString());
        } catch (final IOException connectionException) {
            return OperationResult.failure(checkFailedError(connectionException.toString()));
        } catch (final InterruptedException interruptedCheck) {
            Thread.currentThread().interrupt();
            return OperationResult.failure(checkFailedError(interruptedCheck.toString()));
        }
        if (response.statusCode() == HTTP_NOT_FOUND) {
            return OperationResult.success(Optional.empty());
        }
        if (response.statusCode() != 200) {
            return OperationResult.failure(checkFailedError("GitHub answered HTTP " + response.statusCode() + "."));
        }
        try {
            return OperationResult.success(
                    readNewerRelease(JsonParser.parse(response.body()), currentVersion, installMethod));
        } catch (final JsonSyntaxException unreadableAnswer) {
            return OperationResult.failure(checkFailedError(unreadableAnswer.toString()));
        }
    }

    private Optional<AvailableUpdate> readNewerRelease(
            final JsonValue answer, final AppVersion currentVersion, final InstallMethod installMethod) {
        if (!(answer instanceof JsonObject release)
                || !(release.getValue("tag_name").orElse(null) instanceof JsonString tagName)) {
            throw new JsonSyntaxException("the answer describes no release");
        }
        final Optional<AppVersion> latestVersion = AppVersion.parse(tagName.value());
        if (isTrue(release, "draft") || isTrue(release, "prerelease")
                || latestVersion.isEmpty() || !latestVersion.get().isNewerThan(currentVersion)) {
            return Optional.empty();
        }
        final AppVersion newVersion = latestVersion.get();
        final Optional<ReleaseFile> installer = installMethod == InstallMethod.BY_HAND
                ? Optional.empty()
                : findReleaseFile(release, installMethod.getInstallerFileName(newVersion));
        return Optional.of(new AvailableUpdate(
                newVersion,
                updateSource.getReleasePageUrl(newVersion),
                installer.isPresent() ? installMethod : InstallMethod.BY_HAND,
                installer));
    }

    /**
     * A file without a recorded SHA-256 can't be verified, so it counts as missing.
     */
    private static Optional<ReleaseFile> findReleaseFile(final JsonObject release, final String fileName) {
        if (!(release.getValue("assets").orElse(null) instanceof JsonArray assets)) {
            return Optional.empty();
        }
        for (final JsonValue assetValue : assets.values()) {
            if (assetValue instanceof JsonObject asset
                    && asset.getValue("name").orElse(null) instanceof JsonString name
                    && name.value().equals(fileName)
                    && asset.getValue("digest").orElse(null) instanceof JsonString digest
                    && asset.getValue("size").orElse(null) instanceof JsonNumber size) {
                final Matcher digestMatcher = SHA256_DIGEST.matcher(digest.value());
                if (digestMatcher.matches()) {
                    return Optional.of(new ReleaseFile(fileName, digestMatcher.group(1), size.longValue()));
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isTrue(final JsonObject release, final String memberName) {
        return release.getValue(memberName).orElse(null) instanceof JsonBoolean flag && flag.value();
    }

    private static UserFacingError checkFailedError(final String technicalDetail) {
        return new UserFacingError(
                "Could not look for updates",
                "ServerCraft could not ask GitHub for the latest version.",
                technicalDetail,
                "Check the internet connection, then try again.");
    }
}
