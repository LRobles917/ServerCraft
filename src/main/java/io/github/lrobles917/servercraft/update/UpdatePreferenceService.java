package io.github.lrobles917.servercraft.update;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonBoolean;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;
import io.github.lrobles917.servercraft.json.JsonWriter;

/**
 * Remembers whether ServerCraft looks for updates by itself, in {@code updates.json} in
 * the config folder: {@code {"checkAutomatically": false}}. It does unless told not to.
 */
public final class UpdatePreferenceService implements Service {

    /**
     * The preference file's name inside the config folder.
     */
    public static final String PREFERENCE_FILE_NAME = "updates.json";

    private static final String CHECK_AUTOMATICALLY = "checkAutomatically";

    private final Path preferenceFile;

    /**
     * @param preferenceFile normally {@code <config>/updates.json}
     */
    public UpdatePreferenceService(final Path preferenceFile) {
        this.preferenceFile = Objects.requireNonNull(preferenceFile, "preferenceFile");
    }

    /**
     * @return true unless the user turned it off. A file that exists but can't be read
     *         counts as off: going online against someone's wish is the worse mistake
     */
    public boolean isAutomaticCheckEnabled() {
        try {
            if (Files.notExists(preferenceFile)) {
                return true;
            }
            return JsonParser.parse(Files.readString(preferenceFile, StandardCharsets.UTF_8))
                            instanceof JsonObject rootObject
                    && rootObject.getValue(CHECK_AUTOMATICALLY).orElse(null) instanceof JsonBoolean checkAutomatically
                    && checkAutomatically.value();
        } catch (final IOException | SecurityException | JsonSyntaxException unreadableFile) {
            return false;
        }
    }

    /**
     * @param isEnabled whether to look for updates automatically from now on
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> setAutomaticCheckEnabled(final boolean isEnabled) {
        try {
            final Path temporaryFile = preferenceFile.resolveSibling(preferenceFile.getFileName() + ".tmp");
            Files.createDirectories(preferenceFile.toAbsolutePath().getParent());
            Files.writeString(temporaryFile,
                    JsonWriter.write(new JsonObject(Map.of(CHECK_AUTOMATICALLY, new JsonBoolean(isEnabled)))) + "\n",
                    StandardCharsets.UTF_8);
            Files.move(temporaryFile, preferenceFile, StandardCopyOption.REPLACE_EXISTING);
            return OperationResult.success(null);
        } catch (final IOException | SecurityException writeException) {
            return OperationResult.failure(new UserFacingError(
                    "The update setting could not be saved",
                    "ServerCraft could not remember whether to look for updates.",
                    writeException.toString(),
                    "Check the permissions of the config folder, then try again."));
        }
    }
}
