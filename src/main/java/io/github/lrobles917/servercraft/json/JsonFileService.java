package io.github.lrobles917.servercraft.json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;

/**
 * Reads and writes one JSON object per file, for ServerCraft's own settings files. A
 * write lands in a temporary file that then replaces the target, so a crash halfway
 * leaves either the old file or the new one, never half of one.
 */
public final class JsonFileService implements Service {

    /**
     * @param jsonFile an existing file holding one JSON object
     * @return the object, or a readable error naming the file; never throws
     */
    public OperationResult<JsonObject> readObject(final Path jsonFile) {
        Objects.requireNonNull(jsonFile, "jsonFile");
        try {
            final JsonValue documentRoot = JsonParser.parse(Files.readString(jsonFile, StandardCharsets.UTF_8));
            return documentRoot instanceof JsonObject rootObject
                    ? OperationResult.success(rootObject)
                    : OperationResult.failure(corruptFileError(jsonFile, "the file is not a JSON object"));
        } catch (final JsonSyntaxException syntaxException) {
            return OperationResult.failure(corruptFileError(jsonFile, syntaxException.getMessage()));
        } catch (final IOException | SecurityException readException) {
            return OperationResult.failure(new UserFacingError(
                    "Settings could not be read",
                    "ServerCraft could not read " + jsonFile + ".",
                    readException.toString(),
                    "Check that the file is there and that you may read it, then try again."));
        }
    }

    /**
     * @param jsonFile   the file to write; its folder is created when missing
     * @param rootObject what to write
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> writeObject(final Path jsonFile, final JsonObject rootObject) {
        Objects.requireNonNull(jsonFile, "jsonFile");
        Objects.requireNonNull(rootObject, "rootObject");
        final Path folder = jsonFile.toAbsolutePath().getParent();
        try {
            Files.createDirectories(folder);
            // Its own name each time: a window and a start at boot may write at once.
            final Path temporaryFile = Files.createTempFile(folder, jsonFile.getFileName() + ".", ".tmp");
            try {
                Files.writeString(temporaryFile, JsonWriter.write(rootObject) + "\n", StandardCharsets.UTF_8);
                Files.move(temporaryFile, jsonFile, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporaryFile);
            }
            return OperationResult.success(null);
        } catch (final IOException | SecurityException writeException) {
            return OperationResult.failure(new UserFacingError(
                    "Settings could not be saved",
                    "ServerCraft could not write " + jsonFile + ".",
                    writeException.toString(),
                    "Check the permissions of the config folder, then save again."));
        }
    }

    private static UserFacingError corruptFileError(final Path jsonFile, final String detail) {
        return new UserFacingError(
                "Settings could not be read",
                jsonFile + " is not valid JSON.",
                detail,
                "Fix the file by hand, then try again.");
    }
}
