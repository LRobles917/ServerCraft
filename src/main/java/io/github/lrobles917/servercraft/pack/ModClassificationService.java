package io.github.lrobles917.servercraft.pack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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
 * Sorts the mods added on top of the pack into server, client, both, or shaderpack,
 * using the checked-in {@code mod-sides.json} keyed by numeric project ID — never
 * slugs. The owner can override or extend the list with a {@code mod-sides.json} in
 * ServerCraft's config folder; it wins over the built-in one, mod by mod.
 *
 * <p>A mod no list mentions comes back in {@link ModClassification#unknownMods()}.
 * {@link ModSideSuggestionService} suggests a side for it and the owner confirms (#43);
 * {@link #saveOwnerSides} keeps the answers in the owner's file (#23).
 */
public final class ModClassificationService implements Service {

    /**
     * The built-in side list, shipped with the app in this class's package.
     */
    static final String SIDES_RESOURCE_NAME = "mod-sides.json";

    /**
     * The owner's side list, in ServerCraft's config folder.
     */
    public static final String OWNER_SIDES_FILE_NAME = "mod-sides.json";

    private final Optional<Path> ownerOverrideFile;

    /**
     * Uses only the built-in side list.
     */
    public ModClassificationService() {
        this(Optional.empty());
    }

    /**
     * @param ownerOverrideFile the owner's {@code mod-sides.json}, if one exists;
     *                           it is merged over the built-in list
     */
    public ModClassificationService(final Optional<Path> ownerOverrideFile) {
        this.ownerOverrideFile = Objects.requireNonNull(ownerOverrideFile, "ownerOverrideFile");
    }

    /**
     * @param mods the mods added on top of the pack, as the instance reader found them
     * @return each mod with its side, and the unclassified ones separately; never throws
     */
    public OperationResult<ModClassification> classifyAll(final List<ModReference> mods) {
        Objects.requireNonNull(mods, "mods");
        return loadSides().flatMap(sides -> classifyWithSides(sides, mods));
    }

    /**
     * Adds the owner's answers to their {@code mod-sides.json}, keeping what it already
     * says about other mods.
     *
     * @param sidesByProjectId the chosen side for each numeric project ID
     * @return success, or a readable error (the file is corrupt or can't be written);
     *         never throws
     */
    public OperationResult<Void> saveOwnerSides(final Map<Integer, ModSide> sidesByProjectId) {
        Objects.requireNonNull(sidesByProjectId, "sidesByProjectId");
        if (sidesByProjectId.isEmpty()) {
            return OperationResult.success(null);
        }
        if (ownerOverrideFile.isEmpty()) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(
                    new IllegalStateException("there is no owner's mod-side list to save to")));
        }
        final Path ownerFile = ownerOverrideFile.get();
        final Path temporaryFile = ownerFile.resolveSibling(ownerFile.getFileName() + ".tmp");
        try {
            final Map<Integer, ModSide> ownerSides = new LinkedHashMap<>();
            if (Files.isRegularFile(ownerFile)) {
                final OperationResult<Map<Integer, ModSide>> storedSides =
                        parseSides(Files.readString(ownerFile), ownerFile.toString());
                if (storedSides.isFailure()) {
                    return OperationResult.failure(storedSides.getError());
                }
                ownerSides.putAll(storedSides.getValue());
            }
            ownerSides.putAll(sidesByProjectId);
            final Map<String, JsonValue> members = new LinkedHashMap<>();
            ownerSides.forEach((projectId, side) ->
                    members.put(String.valueOf(projectId), new JsonString(side.getFileWord())));
            Files.createDirectories(ownerFile.toAbsolutePath().getParent());
            Files.writeString(temporaryFile, JsonWriter.write(new JsonObject(members)) + "\n");
            Files.move(temporaryFile, ownerFile, StandardCopyOption.REPLACE_EXISTING);
            return OperationResult.success(null);
        } catch (final IOException | SecurityException writeException) {
            return OperationResult.failure(new UserFacingError(
                    "Mod choices not saved",
                    "ServerCraft could not write " + ownerFile + ".",
                    writeException.toString(),
                    "Check that the folder is writable, then save again."));
        }
    }

    private OperationResult<ModClassification> classifyWithSides(
            final Map<Integer, ModSide> sides, final List<ModReference> mods) {
        final List<ClassifiedMod> knownMods = mods.stream()
                .flatMap(mod -> Optional.ofNullable(sides.get(mod.projectId()))
                        .map(side -> new ClassifiedMod(mod, side))
                        .stream())
                .toList();
        final List<ModReference> unknownMods = mods.stream()
                .filter(mod -> !sides.containsKey(mod.projectId()))
                .toList();
        return OperationResult.success(new ModClassification(knownMods, unknownMods));
    }

    /**
     * @param configDirectory ServerCraft's config folder
     * @return the service the app uses, with the owner's answers from there
     */
    public static ModClassificationService createForConfigDirectory(final Path configDirectory) {
        return new ModClassificationService(Optional.of(configDirectory.resolve(OWNER_SIDES_FILE_NAME)));
    }

    private OperationResult<Map<Integer, ModSide>> loadSides() {
        return loadBuiltInSides().flatMap(builtInSides -> loadOwnerSides().map(ownerSides -> {
            final Map<Integer, ModSide> sides = new LinkedHashMap<>(builtInSides);
            sides.putAll(ownerSides);
            return sides;
        }));
    }

    /**
     * @return the sides ServerCraft itself knows, by project ID; or a readable error
     */
    public OperationResult<Map<Integer, ModSide>> loadBuiltInSides() {
        try (InputStream resourceStream = getClass().getResourceAsStream(SIDES_RESOURCE_NAME)) {
            if (resourceStream == null) {
                return OperationResult.failure(new UserFacingError(
                        "Mod side list missing",
                        "The app's built-in mod-side list could not be found.",
                        SIDES_RESOURCE_NAME,
                        "Reinstall ServerCraft; mod-sides.json ships with it."));
            }
            final String builtInText = new String(resourceStream.readAllBytes(), StandardCharsets.UTF_8);
            return parseSides(builtInText, "the built-in mod-side list");
        } catch (final IOException | SecurityException resourceException) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(resourceException));
        }
    }

    /**
     * @return the sides the owner chose, by project ID; empty when there are none yet; or a
     *         readable error
     */
    public OperationResult<Map<Integer, ModSide>> loadOwnerSides() {
        try {
            if (ownerOverrideFile.isEmpty() || !Files.isRegularFile(ownerOverrideFile.get())) {
                return OperationResult.success(Map.of());
            }
            final Path overridePath = ownerOverrideFile.get();
            return parseSides(Files.readString(overridePath), overridePath.toString());
        } catch (final IOException | SecurityException overrideException) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(overrideException));
        }
    }

    private static OperationResult<Map<Integer, ModSide>> parseSides(
            final String sidesText, final String sourceDescription) {
        final JsonValue documentRoot;
        try {
            documentRoot = JsonParser.parse(sidesText);
        } catch (final JsonSyntaxException syntaxException) {
            return OperationResult.failure(new UserFacingError(
                    "Mod side list is corrupt",
                    sourceDescription + " is not valid JSON.",
                    syntaxException.getMessage(),
                    "Fix the file, or delete the override to fall back to the built-in list."));
        }
        if (!(documentRoot instanceof JsonObject rootObject)) {
            return OperationResult.failure(new UserFacingError(
                    "Mod side list is corrupt",
                    sourceDescription + " is not a JSON object.",
                    "",
                    "Fix the file, or delete the override to fall back to the built-in list."));
        }
        final Map<Integer, ModSide> sides = new LinkedHashMap<>();
        for (final String projectName : rootObject.getNames()) {
            final JsonValue sideValue = rootObject.getValue(projectName).orElseThrow();
            if (!(sideValue instanceof JsonString sideString)) {
                return OperationResult.failure(new UserFacingError(
                        "Mod side list is corrupt",
                        sourceDescription + " gives project " + projectName + " a side that is not a word.",
                        "",
                        "Each side must be \"both\", \"client\", \"server\" or \"shaderpack\"."));
            }
            final Optional<ModSide> side = ModSide.parse(sideString.value());
            if (side.isEmpty()) {
                return OperationResult.failure(new UserFacingError(
                        "Mod side list is corrupt",
                        sourceDescription + " gives project " + projectName
                                + " the unknown side \"" + sideString.value() + "\".",
                        "",
                        "Each side must be \"both\", \"client\", \"server\" or \"shaderpack\"."));
            }
            try {
                sides.put(Integer.parseInt(projectName), side.get());
            } catch (final NumberFormatException badProjectId) {
                return OperationResult.failure(new UserFacingError(
                        "Mod side list is corrupt",
                        sourceDescription + " is keyed by \"" + projectName + "\", which is not a project ID.",
                        "",
                        "Key the file by numeric CurseForge project ID, never by name or slug."));
            }
        }
        return OperationResult.success(sides);
    }
}
