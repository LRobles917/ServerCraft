package io.github.lrobles917.servercraft.instance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonArray;
import io.github.lrobles917.servercraft.json.JsonNumber;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;
import io.github.lrobles917.servercraft.json.JsonValue;
import io.github.lrobles917.servercraft.pack.ModReference;

/**
 * Reads the owner's CurseForge instance — the optional, owner-only way to pick up mods
 * added on top of the pack. A friend's machine has no instance and needs none: the
 * built-in pack profile is the default ({@code BuiltInPackProfileService}). This service
 * only ever reads the instance; it never writes to it.
 *
 * <p>Sources: {@code minecraftinstance.json} for the pack IDs, the mod loader, the
 * official server-files file ID ({@code installedModpack.installedFile.alternateFileId})
 * and the installed addons; {@code manifest.json} for the pack's name, version and the
 * 162 mod files that belong to the pack. The added mods are the installed addons whose
 * project ID is not in the manifest.
 */
public final class InstanceReaderService implements Service {

    /**
     * The instance's own record, written by CurseForge.
     */
    static final String INSTANCE_FILE_NAME = "minecraftinstance.json";

    /**
     * The pack's manifest, listing the files that belong to the pack itself.
     */
    static final String MANIFEST_FILE_NAME = "manifest.json";

    private final Path instanceDirectory;

    /**
     * @param instanceDirectory the CurseForge instance folder, e.g.
     *                           {@code ~/Games/Minecraft_Mods/Instances/Vault Hunters Third Edition - Remastered}
     */
    public InstanceReaderService(final Path instanceDirectory) {
        this.instanceDirectory = Objects.requireNonNull(instanceDirectory, "instanceDirectory");
    }

    /**
     * @return what the instance says the server needs, or a readable error; never throws
     */
    public OperationResult<InstanceInfo> readInstance() {
        final Path instanceFile = instanceDirectory.resolve(INSTANCE_FILE_NAME);
        final Path manifestFile = instanceDirectory.resolve(MANIFEST_FILE_NAME);
        if (!Files.isRegularFile(instanceFile) || !Files.isRegularFile(manifestFile)) {
            return OperationResult.failure(new UserFacingError(
                    "CurseForge instance not found",
                    "That folder does not hold a CurseForge instance's minecraftinstance.json and manifest.json.",
                    "Looked in: " + instanceDirectory,
                    "Point ServerCraft at the instance folder inside your CurseForge minecraft folder,"
                            + " or skip this: the built-in pack profile is enough, and it is what a friend's machine uses."));
        }
        final OperationResult<JsonObject> instanceRoot = readObjectFile(instanceFile, "the instance file");
        if (instanceRoot.isFailure()) {
            return OperationResult.failure(instanceRoot.getError());
        }
        final OperationResult<JsonObject> manifestRoot = readObjectFile(manifestFile, "the pack manifest");
        if (manifestRoot.isFailure()) {
            return OperationResult.failure(manifestRoot.getError());
        }
        return buildInstanceInfo(instanceRoot.getValue(), manifestRoot.getValue());
    }

    private OperationResult<JsonObject> readObjectFile(final Path file, final String description) {
        try {
            final JsonValue documentRoot = JsonParser.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (!(documentRoot instanceof JsonObject rootObject)) {
                return OperationResult.failure(corruptFileError(
                        description + " is not a JSON object.", file));
            }
            return OperationResult.success(rootObject);
        } catch (final JsonSyntaxException syntaxException) {
            return OperationResult.failure(corruptFileError(
                    description + " is not valid JSON. " + syntaxException.getMessage(), file));
        } catch (final IOException | SecurityException readException) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(readException));
        }
    }

    private OperationResult<InstanceInfo> buildInstanceInfo(
            final JsonObject instanceRoot, final JsonObject manifestRoot) {
        try {
            final int packProjectId = requireInt(instanceRoot, "projectID");
            final int packFileId = requireInt(instanceRoot, "fileID");
            final JsonObject installedModpack = requireObject(instanceRoot, "installedModpack");
            final JsonObject installedFile = requireObject(installedModpack, "installedFile");
            final int serverFilesFileId = requireInt(installedFile, "alternateFileId");
            final String packName = requireString(manifestRoot, "name");
            final String packVersion = requireString(manifestRoot, "version");

            final Optional<JsonObject> baseModLoader = optionalObject(instanceRoot, "baseModLoader");
            final String minecraftVersion = baseModLoader
                    .flatMap(loader -> optionalString(loader, "minecraftVersion"))
                    .or(() -> optionalObject(manifestRoot, "minecraft")
                            .flatMap(minecraft -> optionalString(minecraft, "version")))
                    .orElseThrow(() -> missing("minecraftVersion"));
            final String forgeVersion = baseModLoader
                    .flatMap(loader -> optionalString(loader, "forgeVersion"))
                    .or(() -> forgeVersionFromManifest(manifestRoot))
                    .orElseThrow(() -> missing("forgeVersion"));

            final Set<Integer> packProjectIds = readPackProjectIds(manifestRoot);
            final List<ModReference> addedMods = readAddedMods(instanceRoot, packProjectIds);
            addedMods.sort(Comparator.comparingInt(ModReference::projectId));

            return OperationResult.success(new InstanceInfo(
                    packProjectId,
                    packFileId,
                    serverFilesFileId,
                    packName,
                    packVersion,
                    minecraftVersion,
                    forgeVersion,
                    addedMods));
        } catch (final MissingValueException missingValue) {
            return OperationResult.failure(new UserFacingError(
                    "Instance data incomplete",
                    "The instance files do not record everything ServerCraft reads.",
                    missingValue.getMessage(),
                    "Let CurseForge verify the instance, then try again."
                            + " The built-in pack profile still knows the 4.0.3 values."));
        }
    }

    private static Set<Integer> readPackProjectIds(final JsonObject manifestRoot) {
        final Set<Integer> projectIds = new HashSet<>();
        final JsonArray files = requireArray(manifestRoot, "files");
        for (final JsonValue fileValue : files.values()) {
            if (fileValue instanceof JsonObject fileObject) {
                optionalInt(fileObject, "projectID").ifPresent(projectIds::add);
            }
        }
        return projectIds;
    }

    private static List<ModReference> readAddedMods(
            final JsonObject instanceRoot, final Set<Integer> packProjectIds) {
        final List<ModReference> addedMods = new ArrayList<>();
        final JsonArray installedAddons = requireArray(instanceRoot, "installedAddons");
        for (final JsonValue addonValue : installedAddons.values()) {
            if (!(addonValue instanceof JsonObject addonObject)) {
                continue;
            }
            final Optional<Integer> projectId = optionalInt(addonObject, "addonID");
            final Optional<Integer> fileId = optionalObject(addonObject, "installedFile")
                    .flatMap(installedFile -> optionalInt(installedFile, "id"));
            if (projectId.isEmpty() || fileId.isEmpty() || packProjectIds.contains(projectId.get())) {
                continue;
            }
            final String displayName = optionalString(addonObject, "name")
                    .orElse("project " + projectId.get());
            addedMods.add(new ModReference(projectId.get(), fileId.get(), displayName));
        }
        return addedMods;
    }

    private static Optional<String> forgeVersionFromManifest(final JsonObject manifestRoot) {
        return optionalObject(manifestRoot, "minecraft")
                .flatMap(minecraft -> optionalArray(minecraft, "modLoaders"))
                .flatMap(loaders -> loaders.values().stream()
                        .filter(loaderValue -> loaderValue instanceof JsonObject)
                        .map(loaderValue -> (JsonObject) loaderValue)
                        .findFirst())
                .flatMap(loader -> optionalString(loader, "id"))
                .flatMap(loaderId -> loaderId.startsWith("forge-")
                        ? Optional.of(loaderId.substring("forge-".length()))
                        : Optional.empty());
    }

    private static JsonObject requireObject(final JsonObject object, final String name) {
        return object.getValue(name)
                .filter(value -> value instanceof JsonObject)
                .map(value -> (JsonObject) value)
                .orElseThrow(() -> missing("object '" + name + "'"));
    }

    private static JsonArray requireArray(final JsonObject object, final String name) {
        return object.getValue(name)
                .filter(value -> value instanceof JsonArray)
                .map(value -> (JsonArray) value)
                .orElseThrow(() -> missing("array '" + name + "'"));
    }

    private static int requireInt(final JsonObject object, final String name) {
        return optionalInt(object, name).orElseThrow(() -> missing("number '" + name + "'"));
    }

    private static String requireString(final JsonObject object, final String name) {
        return optionalString(object, name).orElseThrow(() -> missing("string '" + name + "'"));
    }

    private static Optional<JsonObject> optionalObject(final JsonObject object, final String name) {
        return object.getValue(name)
                .filter(value -> value instanceof JsonObject)
                .map(value -> (JsonObject) value);
    }

    private static Optional<JsonArray> optionalArray(final JsonObject object, final String name) {
        return object.getValue(name)
                .filter(value -> value instanceof JsonArray)
                .map(value -> (JsonArray) value);
    }

    private static Optional<Integer> optionalInt(final JsonObject object, final String name) {
        return object.getValue(name)
                .filter(value -> value instanceof JsonNumber)
                .map(value -> ((JsonNumber) value).intValue());
    }

    private static Optional<String> optionalString(final JsonObject object, final String name) {
        return object.getValue(name)
                .filter(value -> value instanceof JsonString)
                .map(value -> ((JsonString) value).value());
    }

    private static MissingValueException missing(final String description) {
        return new MissingValueException("Missing " + description);
    }

    private static UserFacingError corruptFileError(final String detail, final Path file) {
        return new UserFacingError(
                "Instance file is corrupt",
                "A file in the CurseForge instance could not be read.",
                detail + " (" + file + ")",
                "Let CurseForge verify the instance, then try again.");
    }

    /**
     * Internal only: a field the reader needs is absent. Caught at the boundary and
     * turned into a {@link UserFacingError}, never thrown to a caller.
     */
    private static final class MissingValueException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        MissingValueException(final String message) {
            super(message);
        }
    }
}
