package io.github.lrobles917.servercraft.instance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonArray;
import io.github.lrobles917.servercraft.json.JsonBoolean;
import io.github.lrobles917.servercraft.json.JsonNumber;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;
import io.github.lrobles917.servercraft.json.JsonValue;
import io.github.lrobles917.servercraft.pack.ModLoader;
import io.github.lrobles917.servercraft.pack.ModReference;

/**
 * Reads a CurseForge instance: any modpack installed with the CurseForge app, or a profile
 * the owner put together there. It only ever reads the instance; it never writes to it.
 *
 * <p>Sources: {@code minecraftinstance.json} for the pack IDs, the mod loader, the
 * official server-files file ID and the installed addons; {@code manifest.json} for the
 * pack's name, version and the mod files that belong to the pack. A profile the owner put
 * together has no {@code manifest.json}, but CurseForge keeps the same content inside
 * {@code minecraftinstance.json}. The added mods are the installed mods whose project ID
 * is not in the manifest.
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

    /** The number CurseForge has for its Mods category. */
    private static final int MODS_CATEGORY_CLASS = 6;

    /** The number CurseForge has for SHA-1 in a file's list of hashes. */
    private static final int SHA1_HASH_TYPE = 1;

    /** Simple Voice Chat's CurseForge project ID. It needs its own UDP port. */
    private static final int SIMPLE_VOICE_CHAT_PROJECT_ID = 416089;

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
        if (!Files.isRegularFile(instanceFile)) {
            return OperationResult.failure(new UserFacingError(
                    "CurseForge instance not found",
                    "That folder does not hold a CurseForge instance: it has no minecraftinstance.json.",
                    "Looked in: " + instanceDirectory,
                    "Choose the pack's own folder, inside CurseForge's Instances folder."));
        }
        final OperationResult<JsonObject> instanceRoot = readObjectFile(instanceFile, "the instance file");
        if (instanceRoot.isFailure()) {
            return OperationResult.failure(instanceRoot.getError());
        }
        final OperationResult<JsonObject> manifestRoot = Files.isRegularFile(manifestFile)
                ? readObjectFile(manifestFile, "the pack manifest")
                : OperationResult.success(optionalObject(instanceRoot.getValue(), "manifest")
                        .orElse(new JsonObject(Map.of())));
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
            final Optional<JsonObject> baseModLoader = optionalObject(instanceRoot, "baseModLoader");
            final Optional<JsonObject> manifestMinecraft = optionalObject(manifestRoot, "minecraft");
            final String minecraftVersion = baseModLoader
                    .flatMap(loader -> optionalString(loader, "minecraftVersion"))
                    .or(() -> optionalString(instanceRoot, "gameVersion"))
                    .or(() -> manifestMinecraft.flatMap(minecraft -> optionalString(minecraft, "version")))
                    .orElseThrow(() -> missing("minecraftVersion"));
            final Optional<String> manifestLoaderId = manifestMinecraft.flatMap(InstanceReaderService::readLoaderId);
            final ModLoader modLoader = readModLoader(baseModLoader, manifestLoaderId);
            final String modLoaderVersion = baseModLoader
                    .flatMap(loader -> optionalString(loader, "forgeVersion"))
                    .or(() -> manifestLoaderId
                            .filter(loaderId -> loaderId.contains("-"))
                            .map(loaderId -> loaderId.substring(loaderId.indexOf('-') + 1)))
                    .orElseThrow(() -> missing("forgeVersion"));

            final List<JsonObject> installedMods = readInstalledMods(instanceRoot);
            final Set<Integer> packProjectIds = readPackProjectIds(manifestRoot);
            final List<InstalledMod> modFiles = installedMods.stream()
                    .flatMap(mod -> readInstalledMod(mod).stream())
                    .sorted(Comparator.comparingInt(mod -> mod.reference().projectId()))
                    .toList();

            return OperationResult.success(new InstanceInfo(
                    instanceDirectory,
                    optionalInt(instanceRoot, "projectID").orElse(0),
                    optionalInt(instanceRoot, "fileID").orElse(0),
                    readServerFilesFileId(instanceRoot),
                    optionalString(manifestRoot, "name")
                            .or(() -> optionalString(instanceRoot, "name"))
                            .orElseThrow(() -> missing("string 'name'")),
                    optionalString(manifestRoot, "version").orElse(""),
                    minecraftVersion,
                    modLoader,
                    modLoaderVersion,
                    manifestMinecraft.flatMap(minecraft -> optionalInt(minecraft, "recommendedRam"))
                            .filter(megabytes -> megabytes > 0)
                            .map(OptionalInt::of)
                            .orElse(OptionalInt.empty()),
                    installedMods.stream().anyMatch(mod -> optionalInt(mod, "addonID")
                            .equals(Optional.of(SIMPLE_VOICE_CHAT_PROJECT_ID))),
                    modFiles.stream()
                            .map(InstalledMod::reference)
                            .filter(mod -> !packProjectIds.contains(mod.projectId()))
                            .toList(),
                    modFiles));
        } catch (final MissingValueException missingValue) {
            return OperationResult.failure(new UserFacingError(
                    "Instance data incomplete",
                    "The instance files do not record everything ServerCraft reads.",
                    missingValue.getMessage(),
                    "Open the pack in CurseForge once so it checks its files, then try again."));
        }
    }

    /**
     * @return the author's server files. Some packs record them as the file's server pack,
     *         others only as its alternate file (#38); 0 means none in both places
     */
    private static OptionalInt readServerFilesFileId(final JsonObject instanceRoot) {
        final Optional<JsonObject> installedFile = optionalObject(instanceRoot, "installedModpack")
                .flatMap(installedModpack -> optionalObject(installedModpack, "installedFile"));
        return Stream.of("serverPackFileId", "alternateFileId")
                .flatMap(memberName -> installedFile.flatMap(file -> optionalInt(file, memberName)).stream())
                .filter(fileId -> fileId > 0)
                .mapToInt(Integer::intValue)
                .findFirst();
    }

    private static ModLoader readModLoader(
            final Optional<JsonObject> baseModLoader, final Optional<String> manifestLoaderId) {
        final Optional<Integer> curseForgeType = baseModLoader.flatMap(loader -> optionalInt(loader, "type"));
        final Optional<ModLoader> installedLoader = curseForgeType.flatMap(ModLoader::findByCurseForgeType);
        final Optional<ModLoader> manifestLoader = manifestLoaderId.flatMap(ModLoader::findByManifestId);
        if (curseForgeType.isPresent() && installedLoader.isEmpty()) {
            throw new MissingValueException("Unknown mod loader: baseModLoader.type is " + curseForgeType.get());
        }
        if (installedLoader.isPresent() && manifestLoader.isPresent() && !installedLoader.equals(manifestLoader)) {
            throw new MissingValueException("The instance runs " + installedLoader.get().getDisplayName()
                    + " but its pack is for " + manifestLoader.get().getDisplayName());
        }
        return installedLoader.or(() -> manifestLoader).orElseThrow(() -> missing("mod loader"));
    }

    /**
     * @return the enabled addons that are mods. Resource packs, shaders and the like have
     *         their own category in CurseForge and never belong on a server
     */
    private static List<JsonObject> readInstalledMods(final JsonObject instanceRoot) {
        return requireArray(instanceRoot, "installedAddons").values().stream()
                .filter(JsonObject.class::isInstance)
                .map(JsonObject.class::cast)
                .filter(addon -> optionalInt(addon, "categoryClassID").orElse(MODS_CATEGORY_CLASS)
                        == MODS_CATEGORY_CLASS)
                .filter(addon -> !addon.getValue("isEnabled").equals(Optional.of(new JsonBoolean(false))))
                .toList();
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

    /** Empty for an addon without the IDs that would let a server name it. */
    private static Optional<InstalledMod> readInstalledMod(final JsonObject installedMod) {
        final Optional<Integer> projectId = optionalInt(installedMod, "addonID");
        final Optional<JsonObject> installedFile = optionalObject(installedMod, "installedFile");
        final Optional<Integer> fileId = installedFile.flatMap(file -> optionalInt(file, "id"));
        if (projectId.isEmpty() || fileId.isEmpty()) {
            return Optional.empty();
        }
        final String webAddress = optionalString(installedMod, "webSiteURL").orElse("").replaceAll("/+$", "");
        return Optional.of(new InstalledMod(
                new ModReference(projectId.get(), fileId.get(),
                        optionalString(installedMod, "name").orElse("project " + projectId.get())),
                optionalString(installedMod, "fileNameOnDisk")
                        .filter(name -> !name.isBlank())
                        .or(() -> installedFile.flatMap(file -> optionalString(file, "fileName")))
                        .orElse(""),
                installedFile.flatMap(InstanceReaderService::readSha1),
                webAddress.substring(webAddress.lastIndexOf('/') + 1),
                installedFile.flatMap(file -> optionalArray(file, "gameVersion"))
                        .map(tags -> tags.values().stream()
                                .filter(JsonString.class::isInstance)
                                .map(tag -> ((JsonString) tag).value())
                                .collect(Collectors.toSet()))
                        .orElse(Set.of())));
    }

    private static Optional<String> readSha1(final JsonObject installedFile) {
        return optionalArray(installedFile, "hashes").stream()
                .flatMap(hashes -> hashes.values().stream())
                .filter(JsonObject.class::isInstance)
                .map(JsonObject.class::cast)
                .filter(hash -> optionalInt(hash, "type").or(() -> optionalInt(hash, "algo"))
                        .equals(Optional.of(SHA1_HASH_TYPE)))
                .flatMap(hash -> optionalString(hash, "value").stream())
                .findFirst();
    }

    private static Optional<String> readLoaderId(final JsonObject manifestMinecraft) {
        return optionalArray(manifestMinecraft, "modLoaders")
                .flatMap(loaders -> loaders.values().stream()
                        .filter(JsonObject.class::isInstance)
                        .map(JsonObject.class::cast)
                        .findFirst())
                .flatMap(loader -> optionalString(loader, "id"));
    }

    private static JsonArray requireArray(final JsonObject object, final String name) {
        return object.getValue(name)
                .filter(value -> value instanceof JsonArray)
                .map(value -> (JsonArray) value)
                .orElseThrow(() -> missing("array '" + name + "'"));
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
