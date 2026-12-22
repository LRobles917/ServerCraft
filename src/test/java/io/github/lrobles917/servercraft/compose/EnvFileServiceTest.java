package io.github.lrobles917.servercraft.compose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link EnvFileService}: single-quoted secrets so the key's {@code $} characters stay
 * literal, owner-only permissions where the OS has them, a fresh RCON password, and a
 * file that is never overwritten once written.
 */
class EnvFileServiceTest {

    private static final String KEY_WITH_DOLLARS = "abc$def$$ghi";

    @Test
    void writesSingleQuotedSecretsOwnerOnly(@TempDir final Path dataDirectory) throws IOException {
        final Path envFile = dataDirectory.resolve(".env");
        final EnvFileService envService = new EnvFileService();
        final String rconPassword = envService.generateRconPassword();

        final OperationResult<Void> writeResult =
                envService.writeEnvFile(envFile, KEY_WITH_DOLLARS, rconPassword);

        assertTrue(writeResult.isSuccess(), () -> writeResult.isFailure()
                ? writeResult.getError().toString() : "unexpected failure");
        assertEquals("""
                # Secrets for the generated server. Written once; edit by hand after that.
                CF_API_KEY='abc$def$$ghi'
                RCON_PASSWORD='%s'
                """.formatted(rconPassword), Files.readString(envFile));
        try {
            final Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(envFile);
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    permissions);
        } catch (final UnsupportedOperationException noPosixPermissions) {
            // Windows: nothing to assert about permissions.
        }
    }

    @Test
    void neverOverwritesAnExistingFile(@TempDir final Path dataDirectory) throws IOException {
        final Path envFile = dataDirectory.resolve(".env");
        final EnvFileService envService = new EnvFileService();
        assertTrue(envService.writeEnvFile(envFile, "first-key", "first-password").isSuccess());

        final OperationResult<Void> secondWrite =
                envService.writeEnvFile(envFile, "second-key", "second-password");

        assertTrue(secondWrite.isFailure());
        assertEquals(".env already exists", secondWrite.getError().getErrorTitle());
        assertTrue(Files.readString(envFile).contains("first-key"));
    }

    @Test
    void theRconPasswordIsFreshReadableAndQuotable() {
        final EnvFileService envService = new EnvFileService();
        final String firstPassword = envService.generateRconPassword();
        final String secondPassword = envService.generateRconPassword();

        assertEquals(24, firstPassword.length());
        assertTrue(firstPassword.chars().allMatch(character ->
                Character.isLetterOrDigit(character)));
        assertNotEquals(firstPassword, secondPassword);
    }
}
