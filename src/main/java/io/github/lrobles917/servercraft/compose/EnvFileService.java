package io.github.lrobles917.servercraft.compose;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.Objects;
import java.util.Set;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Writes the server's {@code .env} with the CurseForge API key and a generated RCON
 * password. The file is created with owner-only permissions (where the OS supports
 * that), the key is written single-quoted so its {@code $} characters stay literal
 * (checked in #1: podman-compose and Compose both pass it through intact), and an
 * existing file is never overwritten — it already holds the key.
 */
public final class EnvFileService implements Service {

    private static final String PASSWORD_CHARACTERS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int PASSWORD_LENGTH = 24;

    private final SecureRandom random;

    /**
     * Uses a fresh secure random source.
     */
    public EnvFileService() {
        this(new SecureRandom());
    }

    /**
     * @param random the randomness source, injected for tests
     */
    public EnvFileService(final SecureRandom random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    /**
     * @return a fresh RCON password: 24 letters and digits, nothing that needs quoting
     */
    public String generateRconPassword() {
        final StringBuilder password = new StringBuilder(PASSWORD_LENGTH);
        for (int characterIndex = 0; characterIndex < PASSWORD_LENGTH; characterIndex++) {
            password.append(PASSWORD_CHARACTERS.charAt(random.nextInt(PASSWORD_CHARACTERS.length())));
        }
        return password.toString();
    }

    /**
     * Reads the CurseForge API key back out of an existing {@code .env}, so setup and
     * preflight can tell whether one is stored without ever showing it.
     *
     * @param envFile the {@code .env} to read
     * @return the key, or the empty string when no file or no key is there
     */
    public OperationResult<String> readCurseForgeApiKey(final Path envFile) {
        Objects.requireNonNull(envFile, "envFile");
        if (!Files.isRegularFile(envFile)) {
            return OperationResult.success("");
        }
        try {
            for (final String envLine : Files.readAllLines(envFile, StandardCharsets.UTF_8)) {
                if (envLine.startsWith("CF_API_KEY='") && envLine.endsWith("'")
                        && envLine.length() > "CF_API_KEY='".length()) {
                    return OperationResult.success(
                            envLine.substring("CF_API_KEY='".length(), envLine.length() - 1));
                }
            }
            return OperationResult.success("");
        } catch (final IOException | SecurityException readException) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(readException));
        }
    }

    /**
     * Writes the {@code .env}, once. Never overwrites: if the file exists, the caller is
     * told so and nothing is touched.
     *
     * @param envFile          the {@code .env} to create, normally next to compose.yaml
     * @param curseForgeApiKey  the user's own CurseForge API key
     * @param rconPassword      the password {@link #generateRconPassword()} produced
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> writeEnvFile(
            final Path envFile, final String curseForgeApiKey, final String rconPassword) {
        Objects.requireNonNull(envFile, "envFile");
        Objects.requireNonNull(curseForgeApiKey, "curseForgeApiKey");
        Objects.requireNonNull(rconPassword, "rconPassword");
        if (curseForgeApiKey.contains("'") || rconPassword.contains("'")) {
            return OperationResult.failure(new UserFacingError(
                    "Secret could not be stored",
                    "A secret contains a single quote, which the .env quoting cannot hold.",
                    "",
                    "Choose a CurseForge API key without quotes in it."));
        }
        if (Files.exists(envFile)) {
            return OperationResult.failure(new UserFacingError(
                    ".env already exists",
                    "ServerCraft never overwrites an existing .env file - it already holds the API key.",
                    envFile.toString(),
                    "Edit the file by hand if a value is wrong."));
        }
        final String envContent = "# Secrets for the generated server. Written once; edit by hand after that.\n"
                + "CF_API_KEY='" + curseForgeApiKey + "'\n"
                + "RCON_PASSWORD='" + rconPassword + "'\n";
        try {
            Files.createDirectories(envFile.toAbsolutePath().getParent());
            writeFileOwnerOnly(envFile, envContent);
            return OperationResult.success(null);
        } catch (final IOException | SecurityException writeException) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(writeException));
        }
    }

    /**
     * Writes owner-only where the OS supports POSIX permissions; a brief window with
     * default permissions on the others is the best Java offers there.
     */
    private static void writeFileOwnerOnly(final Path envFile, final String content) throws IOException {
        try (java.nio.channels.SeekableByteChannel channel = Files.newByteChannel(
                envFile,
                Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                        java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")))) {
            channel.write(ByteBuffer.wrap(content.getBytes(StandardCharsets.UTF_8)));
        } catch (final java.lang.UnsupportedOperationException noPosixPermissions) {
            Files.writeString(envFile, content, StandardCharsets.UTF_8);
        }
    }
}
