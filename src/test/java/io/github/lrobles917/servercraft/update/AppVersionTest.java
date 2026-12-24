package io.github.lrobles917.servercraft.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * {@link AppVersion} and {@link AppVersionService}: versions compare as numbers, and the
 * running version is the one in {@code build.gradle.kts}.
 */
class AppVersionTest {

    private static AppVersion version(final String versionText) {
        return AppVersion.parse(versionText).orElseThrow();
    }

    @Test
    void versionsCompareAsNumbersNotText() {
        assertTrue(version("1.10.0").isNewerThan(version("1.9.0")));
        assertFalse(version("1.9.0").isNewerThan(version("1.10.0")));
        assertTrue(version("2.0").isNewerThan(version("1.99.99")));
        assertFalse(version("1.1.0").isNewerThan(version("1.1.0")));
        assertFalse(version("1.1").isNewerThan(version("1.1.0")));
        assertFalse(version("1.1.0").isNewerThan(version("1.1")));
    }

    @Test
    void tagsParseAndAnythingElseDoesNot() {
        assertEquals("1.10.0", version("v1.10.0").toString());
        assertEquals(Optional.empty(), AppVersion.parse("1.2.0-beta"));
        assertEquals(Optional.empty(), AppVersion.parse("latest"));
        assertEquals(Optional.empty(), AppVersion.parse(""));
        assertEquals(Optional.empty(), AppVersion.parse("1.99999999999"));
    }

    @Test
    void theRunningVersionIsTheOneInTheBuildFile() throws IOException {
        final Path buildFile = Path.of(System.getProperty("servercraft.mainSourceDirectory"))
                .resolve("../../../build.gradle.kts").normalize();
        final Matcher versionMatcher = Pattern.compile("gradleProperty\\(\"installerVersion\"\\)\\.getOrElse\\(\"([^\"]+)\"\\)")
                .matcher(Files.readString(buildFile));
        assertTrue(versionMatcher.find());

        assertEquals(versionMatcher.group(1),
                new AppVersionService().readCurrentVersion().getValue().toString());
    }
}
