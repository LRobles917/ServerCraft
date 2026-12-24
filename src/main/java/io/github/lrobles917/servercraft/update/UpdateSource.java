package io.github.lrobles917.servercraft.update;

import java.net.URI;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Where updates come from: this project's releases on GitHub, and nowhere else. Every
 * address is built here rather than taken from GitHub's answer.
 *
 * @param apiBaseUrl GitHub's API, asked for the latest release
 * @param webBaseUrl GitHub's website, which serves the installers and the release pages
 */
public record UpdateSource(URI apiBaseUrl, URI webBaseUrl) {

    /**
     * Lets the installer checks serve a pretend release from the same machine. Only a
     * loopback address is accepted, so it can't send anyone's updates elsewhere.
     */
    public static final String TEST_SERVER_ENVIRONMENT_VARIABLE = "SERVERCRAFT_UPDATE_TEST_SERVER";

    private static final String REPOSITORY = "LRobles917/ServerCraft";
    private static final Pattern LOOPBACK_ADDRESS = Pattern.compile("http://127\\.0\\.0\\.1:\\d{1,5}");
    private static final UpdateSource GITHUB =
            new UpdateSource(URI.create("https://api.github.com"), URI.create("https://github.com"));

    public UpdateSource {
        Objects.requireNonNull(apiBaseUrl, "apiBaseUrl");
        Objects.requireNonNull(webBaseUrl, "webBaseUrl");
    }

    /**
     * @param environment the process environment
     * @return GitHub, or the test server on this machine when one is named
     */
    public static UpdateSource fromEnvironment(final Map<String, String> environment) {
        final String testServer = environment.getOrDefault(TEST_SERVER_ENVIRONMENT_VARIABLE, "");
        if (!LOOPBACK_ADDRESS.matcher(testServer).matches()) {
            return GITHUB;
        }
        return new UpdateSource(URI.create(testServer), URI.create(testServer));
    }

    /**
     * @return the address that describes the latest release; GitHub leaves drafts and
     *         pre-releases out of it
     */
    public URI getLatestReleaseUrl() {
        return apiBaseUrl.resolve("/repos/" + REPOSITORY + "/releases/latest");
    }

    /**
     * @param version a published version
     * @return its page, with the release notes and every installer
     */
    public URI getReleasePageUrl(final AppVersion version) {
        return webBaseUrl.resolve("/" + REPOSITORY + "/releases/tag/v" + version);
    }

    /**
     * @param version  a published version
     * @param fileName one of its files
     * @return where that file is downloaded from
     */
    public URI getDownloadUrl(final AppVersion version, final String fileName) {
        return webBaseUrl.resolve("/" + REPOSITORY + "/releases/download/v" + version + "/" + fileName);
    }
}
