package io.github.lrobles917.servercraft.compose;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Keeps the playit.gg agent's secret key (#8) in its own owner-only file next to
 * {@code compose.yaml}. The tunnel agent's container reads it through
 * {@code SECRET_KEY_FILE}, so the key never appears in {@code .env}, in the container's
 * environment, in {@code compose.yaml} or in a log. Unlike {@code .env}, the key may be
 * replaced or removed from the setup screen: it is the switch that turns the tunnel on.
 */
public final class PlayitKeyFileService implements Service {

    /**
     * The key file's name in the server data directory.
     */
    public static final String KEY_FILE_NAME = "playit-secret-key";

    /**
     * playit.gg keys are long runs of letters and digits (64 hex characters today); this
     * catches a pasted URL, a {@code SECRET_KEY=} line or a truncated key.
     */
    private static final Pattern SECRET_KEY_PATTERN = Pattern.compile("[A-Za-z0-9]{32,256}");

    /**
     * @param keyFile the key file
     * @return true when a key is stored; the key itself is never read back
     */
    public boolean isKeyStored(final Path keyFile) {
        Objects.requireNonNull(keyFile, "keyFile");
        try {
            return Files.isRegularFile(keyFile) && Files.size(keyFile) > 0;
        } catch (final IOException | SecurityException unreadableFile) {
            return false;
        }
    }

    /**
     * Stores the key, replacing any earlier one. The new content lands in an owner-only
     * temporary file that then replaces the key file, so a crash cannot leave half a key.
     *
     * @param keyFile   the key file
     * @param secretKey the key as pasted from playit.gg
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> writeKey(final Path keyFile, final String secretKey) {
        Objects.requireNonNull(keyFile, "keyFile");
        Objects.requireNonNull(secretKey, "secretKey");
        final String trimmedKey = secretKey.trim();
        if (!SECRET_KEY_PATTERN.matcher(trimmedKey).matches()) {
            return OperationResult.failure(new UserFacingError(
                    "That is not a playit.gg secret key",
                    "A secret key is one long run of letters and digits, with nothing else around it.",
                    "",
                    "Copy only the key itself from playit.gg (Agents, then your agent), then save again."));
        }
        final Path temporaryFile = keyFile.resolveSibling(keyFile.getFileName() + ".tmp");
        try {
            Files.createDirectories(keyFile.toAbsolutePath().getParent());
            Files.deleteIfExists(temporaryFile);
            writeFileOwnerOnly(temporaryFile, trimmedKey);
            Files.move(temporaryFile, keyFile, StandardCopyOption.REPLACE_EXISTING);
            return OperationResult.success(null);
        } catch (final IOException | SecurityException writeException) {
            return OperationResult.failure(new UserFacingError(
                    "The playit.gg key could not be stored",
                    "ServerCraft could not write the key file.",
                    writeException.getClass().getSimpleName() + " at " + keyFile,
                    "Check the permissions of the server data folder, then save again."));
        }
    }

    /**
     * Forgets the key, which turns the tunnel off at the next Start.
     *
     * @param keyFile the key file
     * @return success (also when no key was stored), or a readable error; never throws
     */
    public OperationResult<Void> deleteKey(final Path keyFile) {
        Objects.requireNonNull(keyFile, "keyFile");
        try {
            Files.deleteIfExists(keyFile);
            return OperationResult.success(null);
        } catch (final IOException | SecurityException deleteException) {
            return OperationResult.failure(new UserFacingError(
                    "The playit.gg key could not be removed",
                    "ServerCraft could not delete the key file.",
                    deleteException.getClass().getSimpleName() + " at " + keyFile,
                    "Delete the file by hand, then start the server again."));
        }
    }

    /**
     * Writes owner-only where the OS supports POSIX permissions; elsewhere the user's
     * profile folder is the protection, as for {@code .env}.
     */
    private static void writeFileOwnerOnly(final Path file, final String content) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(
                file,
                Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
            channel.write(ByteBuffer.wrap(content.getBytes(StandardCharsets.UTF_8)));
        } catch (final UnsupportedOperationException noPosixPermissions) {
            Files.writeString(file, content, StandardCharsets.UTF_8);
        }
    }
}
