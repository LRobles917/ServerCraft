package io.github.lrobles917.servercraft.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.download.FakeHttpServer;
import org.junit.jupiter.api.Test;

/**
 * {@link UpdateCheckService} against a fake GitHub: only a newer, finished release
 * counts, and every odd answer is a readable error instead of an exception.
 */
class UpdateCheckServiceTest {

    private static final AppVersion CURRENT_VERSION = AppVersion.parse("1.9.0").orElseThrow();
    private static final String SHA256 = "a".repeat(64);

    private static String releaseJson(final String tagName, final String flags, final String digestJson) {
        return """
                {"tag_name": "%s", "html_url": "https://evil.example/", %s
                 "assets": [
                   {"name": "SHA256SUMS", "digest": "sha256:%s", "size": 10},
                   {"name": "ServerCraft-1.10.0-windows-x64.msi", "digest": %s, "size": 34000000,
                    "browser_download_url": "https://evil.example/ServerCraft.msi"}
                 ]}
                """.formatted(tagName, flags, "b".repeat(64), digestJson);
    }

    private static OperationResult<Optional<AvailableUpdate>> check(
            final int statusCode, final String body, final InstallMethod installMethod) throws IOException {
        try (FakeHttpServer server = new FakeHttpServer(request -> new FakeHttpServer.Response(
                statusCode, "application/json", body.getBytes(StandardCharsets.UTF_8)))) {
            return new UpdateCheckService(new UpdateSource(server.getBaseUri(), URI.create("https://github.com")))
                    .findUpdate(CURRENT_VERSION, installMethod);
        }
    }

    private static Optional<AvailableUpdate> findIn(final String body) throws IOException {
        return check(200, body, InstallMethod.WINDOWS_INSTALLER).getValue();
    }

    @Test
    void aNewerReleaseIsFoundWithTheInstallerForThisComputer() throws IOException {
        final AvailableUpdate update =
                findIn(releaseJson("v1.10.0", "", "\"sha256:" + SHA256 + "\"")).orElseThrow();

        assertEquals("1.10.0", update.version().toString());
        assertTrue(update.isInstallable());
        assertEquals(new ReleaseFile("ServerCraft-1.10.0-windows-x64.msi", SHA256, 34_000_000L),
                update.installer().orElseThrow());
        assertEquals("https://github.com/LRobles917/ServerCraft/releases/tag/v1.10.0",
                update.releasePageUrl().toString(), "addresses in the answer are never used");
    }

    @Test
    void theSameAnOlderADraftAndAPreReleaseAreNotUpdates() throws IOException {
        final String digest = "\"sha256:" + SHA256 + "\"";
        assertEquals(Optional.empty(), findIn(releaseJson("v1.9.0", "", digest)));
        assertEquals(Optional.empty(), findIn(releaseJson("v1.8.5", "", digest)));
        assertEquals(Optional.empty(), findIn(releaseJson("v1.10.0", "\"draft\": true,", digest)));
        assertEquals(Optional.empty(), findIn(releaseJson("v1.10.0", "\"prerelease\": true,", digest)));
        assertEquals(Optional.empty(), findIn(releaseJson("v1.10.0-beta", "", digest)));
        assertEquals(Optional.empty(), check(404, "{}", InstallMethod.WINDOWS_INSTALLER).getValue());
    }

    @Test
    void withoutAnInstallerItCanVerifyTheUpdateIsDoneByHand() throws IOException {
        final AvailableUpdate noDigest = findIn(releaseJson("v1.10.0", "", "null")).orElseThrow();
        final AvailableUpdate noPackage = check(200,
                releaseJson("v1.10.0", "", "\"sha256:" + SHA256 + "\""), InstallMethod.RPM_PACKAGE)
                .getValue().orElseThrow();
        final AvailableUpdate sourceCheckout = check(200,
                releaseJson("v1.10.0", "", "\"sha256:" + SHA256 + "\""), InstallMethod.BY_HAND)
                .getValue().orElseThrow();

        for (final AvailableUpdate update : java.util.List.of(noDigest, noPackage, sourceCheckout)) {
            assertFalse(update.isInstallable());
            assertEquals(InstallMethod.BY_HAND, update.installMethod());
        }
    }

    @Test
    void errorsAndUnreadableAnswersAreReadableFailures() throws IOException {
        assertTrue(check(403, "{\"message\": \"API rate limit exceeded\"}", InstallMethod.BY_HAND).isFailure());
        assertTrue(check(500, "", InstallMethod.BY_HAND).isFailure());
        assertTrue(check(200, "<html>sign in to the hotel Wi-Fi</html>", InstallMethod.BY_HAND).isFailure());
        assertTrue(check(200, "[]", InstallMethod.BY_HAND).isFailure());
    }

    @Test
    void beingOfflineOrTooSlowIsAFailureNotAnException() throws IOException {
        final URI nobodyListens = URI.create("http://127.0.0.1:1");
        assertTrue(new UpdateCheckService(new UpdateSource(nobodyListens, nobodyListens))
                .findUpdate(CURRENT_VERSION, InstallMethod.BY_HAND).isFailure());

        try (FakeHttpServer slowServer = new FakeHttpServer(request -> {
            sleepFor(Duration.ofSeconds(3));
            return new FakeHttpServer.Response(200, "application/json", new byte[0]);
        })) {
            assertTrue(new UpdateCheckService(
                    new UpdateSource(slowServer.getBaseUri(), slowServer.getBaseUri()), Duration.ofMillis(200))
                    .findUpdate(CURRENT_VERSION, InstallMethod.BY_HAND).isFailure());
        }
    }

    @Test
    void theRequestGivesNothingAwayAboutTheUser() throws IOException {
        try (FakeHttpServer server = new FakeHttpServer(request ->
                new FakeHttpServer.Response(404, "application/json", new byte[0]))) {
            new UpdateCheckService(new UpdateSource(server.getBaseUri(), server.getBaseUri()))
                    .findUpdate(CURRENT_VERSION, InstallMethod.WINDOWS_INSTALLER);

            final String requestHead = server.getRecordedRequests().getFirst().head();
            assertTrue(requestHead.startsWith("GET /repos/LRobles917/ServerCraft/releases/latest "), requestHead);
            assertTrue(requestHead.contains("User-Agent: ServerCraft\r\n"), requestHead);
            assertFalse(requestHead.contains(System.getProperty("user.name")), requestHead);
            assertFalse(requestHead.contains(CURRENT_VERSION.toString()), requestHead);
        }
    }

    @Test
    void onlyThisMachineCanStandInForGitHub() {
        final String variableName = UpdateSource.TEST_SERVER_ENVIRONMENT_VARIABLE;
        final URI gitHubApi = URI.create("https://api.github.com");

        assertEquals(gitHubApi, UpdateSource.fromEnvironment(Map.of()).apiBaseUrl());
        for (final String elsewhere : java.util.List.of("https://evil.example", "http://127.0.0.1.evil.example:80",
                "http://127.0.0.1:80@evil.example", "http://127.0.0.1:80/path")) {
            assertEquals(gitHubApi,
                    UpdateSource.fromEnvironment(Map.of(variableName, elsewhere)).apiBaseUrl(), elsewhere);
        }
        assertEquals(URI.create("http://127.0.0.1:8123"),
                UpdateSource.fromEnvironment(Map.of(variableName, "http://127.0.0.1:8123")).webBaseUrl());
    }

    private static void sleepFor(final Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (final InterruptedException interruptedSleep) {
            Thread.currentThread().interrupt();
        }
    }
}
