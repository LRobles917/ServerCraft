package io.github.lrobles917.servercraft.compose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link PlayitKeyFileService}: the playit.gg key lives in its own owner-only file that
 * can be replaced or removed, and something that isn't a key is refused.
 */
class PlayitKeyFileServiceTest {

    /** Shaped like a real key (64 hex characters); not a real one. */
    private static final String SAMPLE_KEY = "0123456789abcdef".repeat(4);

    @Test
    void aKeyIsStoredOwnerOnlyWithoutSurroundingSpace(@TempDir final Path dataDirectory) throws IOException {
        final Path keyFile = dataDirectory.resolve(PlayitKeyFileService.KEY_FILE_NAME);

        final OperationResult<Void> writeResult = new PlayitKeyFileService().writeKey(keyFile, "  " + SAMPLE_KEY + "\n");

        assertTrue(writeResult.isSuccess());
        assertEquals(SAMPLE_KEY, Files.readString(keyFile));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(keyFile)));
        assertTrue(new PlayitKeyFileService().isKeyStored(keyFile));
        assertFalse(Files.exists(dataDirectory.resolve(PlayitKeyFileService.KEY_FILE_NAME + ".tmp")));
    }

    @Test
    void aNewKeyReplacesTheOldOne(@TempDir final Path dataDirectory) throws IOException {
        final Path keyFile = dataDirectory.resolve(PlayitKeyFileService.KEY_FILE_NAME);
        final PlayitKeyFileService keyFileService = new PlayitKeyFileService();
        assertTrue(keyFileService.writeKey(keyFile, SAMPLE_KEY).isSuccess());

        final String replacementKey = "fedcba9876543210".repeat(4);
        assertTrue(keyFileService.writeKey(keyFile, replacementKey).isSuccess());

        assertEquals(replacementKey, Files.readString(keyFile));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(keyFile)));
    }

    @Test
    void somethingThatIsNotAKeyIsRefusedAndNothingIsWritten(@TempDir final Path dataDirectory) {
        final Path keyFile = dataDirectory.resolve(PlayitKeyFileService.KEY_FILE_NAME);
        final PlayitKeyFileService keyFileService = new PlayitKeyFileService();

        for (final String notAKey : new String[] {
                "SECRET_KEY=" + SAMPLE_KEY, "https://playit.gg/account/agents", "abc123", ""}) {
            final OperationResult<Void> writeResult = keyFileService.writeKey(keyFile, notAKey);
            assertTrue(writeResult.isFailure(), notAKey);
            assertEquals("That is not a playit.gg secret key", writeResult.getError().getErrorTitle());
        }
        assertFalse(Files.exists(keyFile));
    }

    @Test
    void deletingTheKeyTurnsTheTunnelOffAndIsFineWhenNoneIsStored(@TempDir final Path dataDirectory) {
        final Path keyFile = dataDirectory.resolve(PlayitKeyFileService.KEY_FILE_NAME);
        final PlayitKeyFileService keyFileService = new PlayitKeyFileService();
        assertTrue(keyFileService.writeKey(keyFile, SAMPLE_KEY).isSuccess());

        assertTrue(keyFileService.deleteKey(keyFile).isSuccess());
        assertFalse(keyFileService.isKeyStored(keyFile));
        assertTrue(keyFileService.deleteKey(keyFile).isSuccess());
    }

    @Test
    void anEmptyFileIsNotAStoredKey(@TempDir final Path dataDirectory) throws IOException {
        final Path keyFile = Files.createFile(dataDirectory.resolve(PlayitKeyFileService.KEY_FILE_NAME));

        assertFalse(new PlayitKeyFileService().isKeyStored(keyFile));
    }
}
