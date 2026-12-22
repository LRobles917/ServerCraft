package io.github.lrobles917.servercraft.theme;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;
import io.github.lrobles917.servercraft.json.JsonValue;
import io.github.lrobles917.servercraft.json.JsonWriter;

/**
 * Remembers the window's theme between launches in {@code launcher.json} in the config
 * folder: {@code {"theme": "dark"}}. A missing or unreadable file means the light
 * default; a lost preference is never worth an error dialog.
 */
public final class ThemePreferenceService implements Service {

    /**
     * The preference file's name inside the config folder.
     */
    public static final String PREFERENCE_FILE_NAME = "launcher.json";

    private final Path preferenceFile;

    /**
     * @param preferenceFile where the preference is kept, normally
     *                       {@code <config>/launcher.json}
     */
    public ThemePreferenceService(final Path preferenceFile) {
        this.preferenceFile = Objects.requireNonNull(preferenceFile, "preferenceFile");
    }

    /**
     * @return the saved theme, or {@link Theme#LIGHT} when none is saved or the file
     *         cannot be read; never throws
     */
    public Theme readTheme() {
        try {
            if (!Files.isRegularFile(preferenceFile)) {
                return Theme.LIGHT;
            }
            final JsonValue documentRoot =
                    JsonParser.parse(Files.readString(preferenceFile, StandardCharsets.UTF_8));
            if (!(documentRoot instanceof JsonObject rootObject)) {
                return Theme.LIGHT;
            }
            return rootObject.getValue("theme")
                    .filter(JsonString.class::isInstance)
                    .map(themeValue -> ((JsonString) themeValue).value())
                    .flatMap(Theme::parse)
                    .orElse(Theme.LIGHT);
        } catch (final IOException | SecurityException | JsonSyntaxException unreadableFile) {
            return Theme.LIGHT;
        }
    }

    /**
     * @param theme the theme to remember
     * @return success, or a readable error if the config folder cannot be written; never
     *         throws
     */
    public OperationResult<Void> writeTheme(final Theme theme) {
        Objects.requireNonNull(theme, "theme");
        final Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("theme", new JsonString(theme.getSettingsName()));
        try {
            final Path temporaryFile = preferenceFile.resolveSibling(preferenceFile.getFileName() + ".tmp");
            Files.createDirectories(preferenceFile.toAbsolutePath().getParent());
            Files.writeString(temporaryFile, JsonWriter.write(new JsonObject(members)) + "\n",
                    StandardCharsets.UTF_8);
            Files.move(temporaryFile, preferenceFile, StandardCopyOption.REPLACE_EXISTING);
            return OperationResult.success(null);
        } catch (final IOException | SecurityException writeException) {
            return OperationResult.failure(new UserFacingError(
                    "Theme could not be saved",
                    "ServerCraft could not remember the theme for the next launch.",
                    writeException.toString(),
                    "Check the permissions of the config folder. The theme still applies until you close the window."));
        }
    }
}
