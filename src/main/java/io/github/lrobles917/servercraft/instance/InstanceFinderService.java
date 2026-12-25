package io.github.lrobles917.servercraft.instance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.json.JsonFileService;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;

/**
 * Finds the CurseForge instances on this PC. The CurseForge app writes down where the
 * owner keeps them, in its own {@code storage.json}; its usual folder is looked at too.
 * Finding none is never an error: a folder can still be chosen by hand.
 */
public final class InstanceFinderService implements Service {

    private static final String INSTANCES_FOLDER_NAME = "Instances";

    private final Path curseForgeSettingsFile;
    private final List<Path> usualMinecraftFolders;

    /**
     * @param curseForgeSettingsFile the CurseForge app's {@code storage.json}
     * @param usualMinecraftFolders  the folders CurseForge uses until the owner picks one
     */
    public InstanceFinderService(final Path curseForgeSettingsFile, final List<Path> usualMinecraftFolders) {
        this.curseForgeSettingsFile = Objects.requireNonNull(curseForgeSettingsFile, "curseForgeSettingsFile");
        this.usualMinecraftFolders = List.copyOf(usualMinecraftFolders);
    }

    /**
     * Checked on Linux; the Windows and macOS places are where the app's other data is, and
     * are checked in #11.
     *
     * @param environment     the process environment
     * @param operatingSystem the {@code os.name} system property
     * @param homeDirectory   the user's home folder
     * @return the finder for that system
     */
    public static InstanceFinderService createFor(
            final Map<String, String> environment, final String operatingSystem, final Path homeDirectory) {
        final String systemName = operatingSystem.toLowerCase(Locale.ROOT);
        final Path applicationData;
        if (systemName.contains("win")) {
            applicationData = Optional.ofNullable(environment.get("APPDATA"))
                    .filter(folder -> !folder.isBlank())
                    .map(Path::of)
                    .orElse(homeDirectory.resolve("AppData").resolve("Roaming"));
        } else if (systemName.contains("mac")) {
            applicationData = homeDirectory.resolve("Library").resolve("Application Support");
        } else {
            applicationData = Optional.ofNullable(environment.get("XDG_CONFIG_HOME"))
                    .filter(folder -> !folder.isBlank())
                    .map(Path::of)
                    .orElse(homeDirectory.resolve(".config"));
        }
        return new InstanceFinderService(
                applicationData.resolve("CurseForge").resolve("storage.json"),
                List.of(
                        homeDirectory.resolve("curseforge").resolve("minecraft"),
                        homeDirectory.resolve("Documents").resolve("curseforge").resolve("minecraft")));
    }

    /**
     * @return the instances that can be read, by name; empty when there are none
     */
    public List<FoundInstance> findInstances() {
        return Stream.concat(readChosenMinecraftFolder().stream(), usualMinecraftFolders.stream())
                .map(minecraftFolder -> minecraftFolder.resolve(INSTANCES_FOLDER_NAME))
                .distinct()
                .flatMap(instancesFolder -> listFolders(instancesFolder).stream())
                .flatMap(instanceFolder -> readInstance(instanceFolder).stream())
                .sorted(Comparator.comparing(FoundInstance::describe, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /**
     * The app's file also holds its sign-in, so nothing but this one value is ever used, and
     * a problem with it is never reported with the file's content.
     */
    private Optional<Path> readChosenMinecraftFolder() {
        if (!Files.isRegularFile(curseForgeSettingsFile)) {
            return Optional.empty();
        }
        final OperationResult<JsonObject> settingsResult =
                new JsonFileService().readObject(curseForgeSettingsFile);
        if (settingsResult.isFailure()) {
            return Optional.empty();
        }
        try {
            // Each value in the file is itself JSON, written as text.
            return getText(settingsResult.getValue(), "minecraft-settings")
                    .map(JsonParser::parse)
                    .filter(JsonObject.class::isInstance)
                    .flatMap(minecraftSettings -> getText((JsonObject) minecraftSettings, "minecraftRoot"))
                    .filter(folder -> !folder.isBlank())
                    .map(Path::of);
        } catch (final JsonSyntaxException | InvalidPathException unusableValue) {
            return Optional.empty();
        }
    }

    private static List<Path> listFolders(final Path instancesFolder) {
        if (!Files.isDirectory(instancesFolder)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(instancesFolder)) {
            return children.filter(Files::isDirectory).toList();
        } catch (final IOException | SecurityException unreadableFolder) {
            return List.of();
        }
    }

    private static Optional<FoundInstance> readInstance(final Path instanceFolder) {
        final OperationResult<InstanceInfo> instanceResult = new InstanceReaderService(instanceFolder).readInstance();
        return instanceResult.isSuccess()
                ? Optional.of(new FoundInstance(instanceFolder, instanceResult.getValue()))
                : Optional.empty();
    }

    private static Optional<String> getText(final JsonObject object, final String memberName) {
        return object.getValue(memberName)
                .filter(JsonString.class::isInstance)
                .map(value -> ((JsonString) value).value());
    }
}
