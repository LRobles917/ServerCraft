package io.github.lrobles917.servercraft.profile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonFileService;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonValue;
import io.github.lrobles917.servercraft.pack.BuiltInPackSource;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.SettingsFileService;

/**
 * The saved servers (#39). Each has {@code profiles/<id>/profile.json} in the config
 * folder; {@code host.json} next to it says which one is active and holds what they
 * share: the ports and the tunnel addresses.
 *
 * <p>Before #39 there was one server, in {@code server.json}. The first time this service
 * needs {@code host.json} and finds only that, it turns it into the first profile.
 * {@code host.json} is written last, so an interrupted conversion simply runs again, and
 * {@code server.json} is left as it was for an older ServerCraft.
 */
public final class ProfileStoreService implements Service {

    static final String HOST_FILE_NAME = "host.json";
    static final String PROFILES_FOLDER_NAME = "profiles";
    static final String PROFILE_FILE_NAME = "profile.json";
    static final String SINGLE_SERVER_FILE_NAME = "server.json";

    /**
     * The first server's world stays where it was before #39. Under Podman the folder
     * belongs to the container's user, and Linux refuses to move it to another folder.
     */
    static final String FIRST_WORLD_FOLDER = "data";

    /** The parent folder of every other server's folder, inside the data folder. */
    static final String SERVERS_FOLDER_NAME = "servers";

    private static final String ACTIVE_PROFILE_MEMBER = "activeProfile";
    private static final String NAME_MEMBER = "name";
    private static final String WORLD_FOLDER_MEMBER = "worldFolder";
    private static final String PACK_MEMBER = "pack";

    /** The settings every server shares, kept in {@code host.json}. */
    private static final Set<String> SHARED_SETTING_NAMES =
            Set.of("gamePort", "voicePort", "gameTunnelAddress", "voiceTunnelAddress");

    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
    private static final int LONGEST_ID = 40;
    private static final int LONGEST_NAME = 60;

    /** Names Windows doesn't allow for a folder. */
    private static final Pattern WINDOWS_DEVICE_NAME = Pattern.compile("con|prn|aux|nul|com[0-9]|lpt[0-9]");

    private final Path configDirectory;
    private final Path dataDirectory;
    private final Path cacheDirectory;
    private final JsonFileService jsonFileService = new JsonFileService();
    private final SettingsFileService settingsFileService = new SettingsFileService();

    /**
     * @param appPaths the per-OS folders the servers' settings and worlds live in
     */
    public ProfileStoreService(final AppPathsService appPaths) {
        Objects.requireNonNull(appPaths, "appPaths");
        this.configDirectory = appPaths.getConfigDirectory();
        this.dataDirectory = appPaths.getDataDirectory();
        this.cacheDirectory = appPaths.getCacheDirectory();
    }

    /**
     * @return true once setup has been saved, by this version or an earlier one
     */
    public boolean isConfigured() {
        return Files.isRegularFile(getHostFile()) || Files.isRegularFile(getSingleServerFile());
    }

    /**
     * @return the server Start starts, with the defaults when nothing has been set up yet;
     *         or a readable error; never throws
     */
    public OperationResult<ServerProfile> loadActiveProfile() {
        return readHostValues().flatMap(hostValues -> loadProfile(getActiveId(hostValues), hostValues));
    }

    /**
     * @return the active server's folder name under {@code profiles/}, even when its own
     *         file can't be read; or a readable error
     */
    public OperationResult<String> readActiveProfileId() {
        return readHostValues().map(ProfileStoreService::getActiveId);
    }

    /**
     * Saves the active server. Its ports and tunnel addresses become every server's.
     *
     * @param settings the settings to store
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> saveActiveSettings(final ServerSettings settings) {
        Objects.requireNonNull(settings, "settings");
        return loadActiveProfile().flatMap(activeProfile -> saveProfile(activeProfile.withSettings(settings)));
    }

    /**
     * Saves the active server along with the pack it runs. The first server ever saved is
     * named after its pack.
     *
     * @param settings the settings to store
     * @param pack     the pack Start starts, with every added mod sorted
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> saveActiveServer(final ServerSettings settings, final ResolvedPack pack) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(pack, "pack");
        final String packName = pack.definition().packName();
        return loadActiveProfile().flatMap(activeProfile -> {
            final boolean isFirstSave = !isConfigured() && !Files.exists(getProfileFile(activeProfile.id()));
            final ServerProfile savedProfile = isFirstSave
                    ? new ServerProfile(
                            createIdFromName(packName), packName, FIRST_WORLD_FOLDER, settings, Optional.of(pack))
                    : activeProfile.withSettings(settings).withPack(pack);
            return writeProfile(savedProfile).flatMap(ignoredWrite -> writeHostFile(savedProfile.id(), settings));
        });
    }

    /**
     * Saves one server, active or not. Its ports and tunnel addresses become every server's.
     *
     * @param profile the server to store
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> saveProfile(final ServerProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return readActiveProfileId().flatMap(activeId -> writeProfile(profile)
                .flatMap(ignoredWrite -> writeHostFile(activeId, profile.settings())));
    }

    /**
     * @return every saved server by name, none before setup; or a readable error
     */
    public OperationResult<List<ProfileEntry>> listProfiles() {
        if (!isConfigured()) {
            return OperationResult.success(List.of());
        }
        final OperationResult<JsonObject> hostResult = readHostValues();
        if (hostResult.isFailure()) {
            return OperationResult.failure(hostResult.getError());
        }
        final JsonObject hostValues = hostResult.getValue();
        final String activeId = getActiveId(hostValues);
        final List<String> ids;
        try (Stream<Path> profileFolders = Files.list(configDirectory.resolve(PROFILES_FOLDER_NAME))) {
            ids = new ArrayList<>(profileFolders
                    .filter(profileFolder -> Files.exists(profileFolder.resolve(PROFILE_FILE_NAME)))
                    .map(profileFolder -> profileFolder.getFileName().toString())
                    .filter(folderName -> ID_PATTERN.matcher(folderName).matches())
                    .toList());
        } catch (final IOException | SecurityException listException) {
            return OperationResult.failure(new UserFacingError(
                    "The saved servers could not be listed",
                    "ServerCraft could not read " + configDirectory.resolve(PROFILES_FOLDER_NAME) + ".",
                    listException.toString(),
                    "Check the permissions of the config folder, then try again."));
        }
        if (!ids.contains(activeId)) {
            ids.add(activeId);
        }
        return OperationResult.success(ids.stream()
                .map(id -> new ProfileEntry(id, id.equals(activeId), loadProfile(id, hostValues)))
                .sorted(Comparator.comparing(ProfileStoreService::getDisplayName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(ProfileEntry::id))
                .toList());
    }

    /**
     * @param nameOrId a server's name, in any case, or its folder name
     * @return the server, or a readable error naming the ones there are
     */
    public OperationResult<ServerProfile> findProfile(final String nameOrId) {
        final String wantedText = Objects.requireNonNull(nameOrId, "nameOrId").trim();
        final OperationResult<List<ProfileEntry>> entriesResult = listProfiles();
        if (entriesResult.isFailure()) {
            return OperationResult.failure(entriesResult.getError());
        }
        final List<ProfileEntry> entries = entriesResult.getValue();
        // A name first: one server's name can be another one's folder name after a rename.
        return entries.stream()
                .filter(entry -> getDisplayName(entry).equalsIgnoreCase(wantedText))
                .findFirst()
                .or(() -> entries.stream().filter(entry -> entry.id().equals(wantedText)).findFirst())
                .map(ProfileEntry::profileResult)
                .orElseGet(() -> OperationResult.failure(new UserFacingError(
                        "No such server",
                        "There is no saved server called \"" + wantedText + "\".",
                        "",
                        entries.isEmpty()
                                ? "Set up your first server in the window."
                                : "The saved servers are: " + entries.stream()
                                        .map(ProfileStoreService::getDisplayName)
                                        .collect(Collectors.joining(", ")) + ".")));
    }

    /**
     * @param id a server's folder name under {@code profiles/}
     * @return that server, or a readable error; never throws
     */
    public OperationResult<ServerProfile> loadProfileById(final String id) {
        Objects.requireNonNull(id, "id");
        if (!ID_PATTERN.matcher(id).matches()) {
            return OperationResult.failure(new UserFacingError(
                    "No such server", "There is no saved server called \"" + id + "\".", "", ""));
        }
        return readHostValues().flatMap(hostValues -> loadProfile(id, hostValues));
    }

    /**
     * Saves another server, with a new world. It doesn't become the active one.
     *
     * @param name     what the owner calls it; it must differ from every other server's name
     * @param settings its settings; the ports and tunnel addresses stay the ones every
     *                 server shares
     * @param pack     the pack it runs, with every added mod sorted
     * @return the new server, or a readable error; never throws
     */
    public OperationResult<ServerProfile> createProfile(
            final String name, final ServerSettings settings, final ResolvedPack pack) {
        return prepareProfile(name, settings, pack)
                .flatMap(newProfile -> addProfile(newProfile).map(ignoredWrite -> newProfile));
    }

    /**
     * Picks a new server's folders without writing anything, so its world can be put in
     * place before {@link #addProfile} makes it a server.
     *
     * @param name     what the owner calls it
     * @param settings its settings
     * @param pack     the pack it runs, with every added mod sorted
     * @return the server to add, or a readable error; never throws
     */
    public OperationResult<ServerProfile> prepareProfile(
            final String name, final ServerSettings settings, final ResolvedPack pack) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(pack, "pack");
        if (!isConfigured()) {
            return OperationResult.failure(new UserFacingError(
                    "No server yet", "Another server can be added once the first one is set up.", "",
                    "Save the setup screen first."));
        }
        return checkName(name, Optional.empty()).map(checkedName -> {
            final String id = createUnusedId(checkedName);
            return new ServerProfile(id, checkedName, getWorldFolderFor(id), settings, Optional.of(pack));
        });
    }

    /**
     * @param newProfile a server from {@link #prepareProfile}
     * @return success once it is in the list, or a readable error; never throws
     */
    public OperationResult<Void> addProfile(final ServerProfile newProfile) {
        return writeProfile(Objects.requireNonNull(newProfile, "newProfile"));
    }

    /**
     * Changes what a server is called. Its folders keep their names.
     *
     * @param id      the server's folder name
     * @param newName its new name
     * @return the renamed server, or a readable error; never throws
     */
    public OperationResult<ServerProfile> renameProfile(final String id, final String newName) {
        return checkName(newName, Optional.of(id)).flatMap(checkedName -> loadProfileById(id).flatMap(profile -> {
            final ServerProfile renamedProfile = profile.withName(checkedName);
            return writeProfile(renamedProfile).map(ignoredWrite -> renamedProfile);
        }));
    }

    /**
     * @param name  the name the owner typed
     * @param ownId the server that is to have it, so its present name is allowed; empty for
     *              a new one
     * @return the name without spaces around it, or a readable error when it can't be used
     */
    public OperationResult<String> checkName(final String name, final Optional<String> ownId) {
        final String trimmedName = Objects.requireNonNull(name, "name").trim();
        return listProfiles().flatMap(entries -> findNameProblem(trimmedName, entries.stream()
                .filter(entry -> ownId.filter(entry.id()::equals).isEmpty())
                .toList())
                .<OperationResult<String>>map(OperationResult::failure)
                .orElseGet(() -> OperationResult.success(trimmedName)));
    }

    /**
     * @param wantedName the name to use if it is free, e.g. the pack's
     * @return that name, or the first free one of "name 2", "name 3" and so on
     */
    public String suggestName(final String wantedName) {
        final String baseName = wantedName.substring(0, Math.min(wantedName.length(), LONGEST_NAME - 4)).trim();
        final OperationResult<List<ProfileEntry>> entriesResult = listProfiles();
        final List<String> usedNames = entriesResult.isSuccess()
                ? entriesResult.getValue().stream().map(ProfileStoreService::getDisplayName).toList()
                : List.of();
        String candidateName = baseName;
        for (int number = 2; usedNames.stream().anyMatch(candidateName::equalsIgnoreCase); number++) {
            candidateName = baseName + " " + number;
        }
        return candidateName;
    }

    /**
     * Forgets a server. Its world is not touched here: delete {@link #getServerFolder}
     * first, so an interrupted deletion leaves a server that can be deleted again.
     *
     * @param id the server's folder name; the active one is refused
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> deleteProfile(final String id) {
        return requireInactive(id).flatMap(ignoredCheck -> {
            final Path profileFile = getProfileFile(id);
            try {
                Files.deleteIfExists(profileFile);
                try (Stream<Path> leftovers = Files.list(profileFile.getParent())) {
                    if (leftovers.findAny().isEmpty()) {
                        Files.delete(profileFile.getParent());
                    }
                }
                return OperationResult.success(null);
            } catch (final IOException | SecurityException deleteException) {
                return OperationResult.failure(new UserFacingError(
                        "The server could not be deleted",
                        "ServerCraft could not delete " + profileFile.getParent() + ".",
                        deleteException.toString(),
                        "Check the permissions of the config folder, then try again."));
            }
        });
    }

    /**
     * @param id a server's folder name
     * @return success when it isn't the server Start starts, or a readable error
     */
    public OperationResult<Void> requireInactive(final String id) {
        if (!ID_PATTERN.matcher(Objects.requireNonNull(id, "id")).matches()) {
            return OperationResult.failure(new UserFacingError(
                    "No such server", "There is no saved server called \"" + id + "\".", "", ""));
        }
        return readActiveProfileId().flatMap(activeId -> activeId.equals(id)
                ? OperationResult.failure(new UserFacingError(
                        "This server is the active one", "The active server can't be deleted.", "",
                        "Switch to another server first."))
                : OperationResult.success(null));
    }

    /**
     * @param profile a saved server
     * @return the folder that holds only this server's files, for deleting it
     */
    public Path getServerFolder(final ServerProfile profile) {
        return profile.worldFolder().equals(FIRST_WORLD_FOLDER)
                ? dataDirectory.resolve(FIRST_WORLD_FOLDER)
                : dataDirectory.resolve(SERVERS_FOLDER_NAME).resolve(profile.id());
    }

    /**
     * Makes another server the active one. This is only the note of which one it is:
     * {@code ProfileSwitchService} also checks that no server runs and writes compose.yaml.
     *
     * @param profile the server Start starts from now on
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> saveActiveProfile(final ServerProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return writeHostFile(profile.id(), profile.settings());
    }

    /**
     * @param profile a saved server
     * @return where its files live on this machine
     */
    public HostPaths getHostPaths(final ServerProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return new HostPaths(dataDirectory, cacheDirectory, dataDirectory.resolve(profile.worldFolder()));
    }

    private Path getHostFile() {
        return configDirectory.resolve(HOST_FILE_NAME);
    }

    private Path getSingleServerFile() {
        return configDirectory.resolve(SINGLE_SERVER_FILE_NAME);
    }

    private Path getProfileFile(final String id) {
        return configDirectory.resolve(PROFILES_FOLDER_NAME).resolve(id).resolve(PROFILE_FILE_NAME);
    }

    /**
     * @return {@code host.json}'s values, after converting {@code server.json} when that is
     *         all there is; before setup, the defaults, which aren't written
     */
    private OperationResult<JsonObject> readHostValues() {
        final Path hostFile = getHostFile();
        if (!Files.isRegularFile(hostFile)) {
            return Files.isRegularFile(getSingleServerFile())
                    ? convertSingleServer()
                    : settingsFileService.createJsonObject(ServerSettings.defaultSettings())
                            .map(settingValues -> createHostValues(
                                    createIdFromName(getFirstProfileName()), settingValues));
        }
        return jsonFileService.readObject(hostFile).flatMap(hostValues ->
                getText(hostValues, ACTIVE_PROFILE_MEMBER).filter(id -> ID_PATTERN.matcher(id).matches()).isPresent()
                        ? OperationResult.success(hostValues)
                        : OperationResult.failure(new UserFacingError(
                                "Settings are not valid",
                                "It doesn't say which server is active (activeProfile, in " + hostFile + ").",
                                "",
                                "Set activeProfile to the name of a folder in "
                                        + configDirectory.resolve(PROFILES_FOLDER_NAME) + ".")));
    }

    private OperationResult<JsonObject> convertSingleServer() {
        final String firstId = createIdFromName(getFirstProfileName());
        final OperationResult<ServerSettings> settingsResult = settingsFileService.readSettings(getSingleServerFile());
        if (settingsResult.isFailure()) {
            return OperationResult.failure(settingsResult.getError());
        }
        final ServerSettings settings = settingsResult.getValue();
        // Already there: an interrupted conversion wrote it, or host.json was deleted later.
        final OperationResult<Void> profileResult = Files.exists(getProfileFile(firstId))
                ? OperationResult.success(null)
                : writeProfile(new ServerProfile(
                        firstId, getFirstProfileName(), FIRST_WORLD_FOLDER, settings, Optional.empty()));
        return profileResult
                .flatMap(ignoredWrite -> writeHostFile(firstId, settings))
                .flatMap(ignoredWrite -> jsonFileService.readObject(getHostFile()));
    }

    private OperationResult<ServerProfile> loadProfile(final String id, final JsonObject hostValues) {
        final Path profileFile = getProfileFile(id);
        if (!Files.exists(profileFile)) {
            return isConfigured()
                    ? OperationResult.failure(new UserFacingError(
                            "A server's settings are missing",
                            "ServerCraft could not find " + profileFile + ".",
                            "",
                            "Put the file back, or start another server with"
                                    + " servercraft --headless up --profile <name>."))
                    : OperationResult.success(new ServerProfile(
                            id, getFirstProfileName(), FIRST_WORLD_FOLDER, ServerSettings.defaultSettings(),
                            Optional.empty()));
        }
        return jsonFileService.readObject(profileFile)
                .flatMap(profileValues -> createProfileFrom(id, profileValues, hostValues));
    }

    private OperationResult<ServerProfile> createProfileFrom(
            final String id, final JsonObject profileValues, final JsonObject hostValues) {
        final Path profileFile = getProfileFile(id);
        final Optional<String> name = getText(profileValues, NAME_MEMBER).filter(text -> !text.isBlank());
        final Optional<String> worldFolder = getText(profileValues, WORLD_FOLDER_MEMBER)
                .filter(folder -> folder.equals(FIRST_WORLD_FOLDER) || folder.equals(getWorldFolderFor(id)));
        if (name.isEmpty() || worldFolder.isEmpty()) {
            return OperationResult.failure(new UserFacingError(
                    "Settings are not valid",
                    (name.isEmpty()
                            ? "name must not be empty"
                            : "worldFolder must be " + FIRST_WORLD_FOLDER + " or " + getWorldFolderFor(id))
                            + " (in " + profileFile + ").",
                    "",
                    "Fix the file by hand, then try again."));
        }
        final Optional<JsonValue> packValue = profileValues.getValue(PACK_MEMBER);
        final Optional<ResolvedPack> pack = packValue
                .filter(JsonObject.class::isInstance)
                .flatMap(packObject -> StoredPackConverter.readPack((JsonObject) packObject));
        if (packValue.isPresent() && pack.isEmpty()) {
            return OperationResult.failure(new UserFacingError(
                    "Settings are not valid",
                    "The pack this server runs can't be read (pack, in " + profileFile + ").",
                    "",
                    "Fix the file by hand, or delete its \"pack\" part so ServerCraft works it out again."));
        }
        final Map<String, JsonValue> settingValues = new LinkedHashMap<>(profileValues.values());
        for (final String sharedSettingName : SHARED_SETTING_NAMES) {
            settingValues.remove(sharedSettingName);
            hostValues.getValue(sharedSettingName)
                    .ifPresent(sharedValue -> settingValues.put(sharedSettingName, sharedValue));
        }
        return settingsFileService
                .createSettings(new JsonObject(settingValues), profileFile + " or " + getHostFile())
                .map(settings -> new ServerProfile(id, name.get(), worldFolder.get(), settings, pack));
    }

    private OperationResult<Void> writeProfile(final ServerProfile profile) {
        return settingsFileService.createJsonObject(profile.settings()).flatMap(settingValues -> {
            final Map<String, JsonValue> profileValues = new LinkedHashMap<>();
            profileValues.put(NAME_MEMBER, new JsonString(profile.name()));
            profileValues.put(WORLD_FOLDER_MEMBER, new JsonString(profile.worldFolder()));
            settingValues.values().forEach((settingName, settingValue) -> {
                if (!SHARED_SETTING_NAMES.contains(settingName)) {
                    profileValues.put(settingName, settingValue);
                }
            });
            profile.pack().ifPresent(pack ->
                    profileValues.put(PACK_MEMBER, StoredPackConverter.createJsonObject(pack)));
            return jsonFileService.writeObject(getProfileFile(profile.id()), new JsonObject(profileValues));
        });
    }

    private OperationResult<Void> writeHostFile(final String activeId, final ServerSettings settings) {
        return settingsFileService.createJsonObject(settings).flatMap(settingValues ->
                jsonFileService.writeObject(getHostFile(), createHostValues(activeId, settingValues)));
    }

    private static JsonObject createHostValues(final String activeId, final JsonObject settingValues) {
        final Map<String, JsonValue> hostValues = new LinkedHashMap<>();
        hostValues.put(ACTIVE_PROFILE_MEMBER, new JsonString(activeId));
        settingValues.values().forEach((settingName, settingValue) -> {
            if (SHARED_SETTING_NAMES.contains(settingName)) {
                hostValues.put(settingName, settingValue);
            }
        });
        return new JsonObject(hostValues);
    }

    private static Optional<UserFacingError> findNameProblem(final String name, final List<ProfileEntry> entries) {
        final String problem;
        if (name.isEmpty()) {
            problem = "The server needs a name.";
        } else if (name.length() > LONGEST_NAME || name.chars().anyMatch(Character::isISOControl)) {
            problem = "A server's name can be up to " + LONGEST_NAME + " characters, on one line.";
        } else if (entries.stream().anyMatch(entry -> getDisplayName(entry).equalsIgnoreCase(name))) {
            problem = "There is already a server called \"" + name + "\".";
        } else {
            return Optional.empty();
        }
        return Optional.of(new UserFacingError(
                "That name can't be used", problem, "", "Choose another name, then try again."));
    }

    /**
     * @return a folder name nothing uses. A world left behind by a server that is gone
     *         counts as used, so a new server never opens an old world.
     */
    private String createUnusedId(final String name) {
        final String wantedId = createIdFromName(name);
        String candidateId = wantedId;
        for (int number = 2; Files.exists(configDirectory.resolve(PROFILES_FOLDER_NAME).resolve(candidateId))
                || Files.exists(dataDirectory.resolve(SERVERS_FOLDER_NAME).resolve(candidateId)); number++) {
            candidateId = wantedId + "-" + number;
        }
        return candidateId;
    }

    /**
     * @param name a server's name, in any script
     * @return a folder name every OS accepts, e.g. "Ambient Odyssey!" gives "ambient-odyssey"
     */
    static String createIdFromName(final String name) {
        final String plainText = Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-");
        final String shortText = plainText.substring(0, Math.min(plainText.length(), LONGEST_ID));
        final String id = shortText.replaceAll("^-|-$", "");
        if (id.isEmpty()) {
            return "server";
        }
        return WINDOWS_DEVICE_NAME.matcher(id).matches() ? id + "-server" : id;
    }

    private static String getWorldFolderFor(final String id) {
        return SERVERS_FOLDER_NAME + "/" + id + "/data";
    }

    /** The first server is named after its pack: until #39 that was the only one there was. */
    private static String getFirstProfileName() {
        return BuiltInPackSource.getPackDefinition().packName();
    }

    private static String getActiveId(final JsonObject hostValues) {
        return getText(hostValues, ACTIVE_PROFILE_MEMBER).orElseThrow();
    }

    private static String getDisplayName(final ProfileEntry entry) {
        return entry.profileResult().isSuccess() ? entry.profileResult().getValue().name() : entry.id();
    }

    private static Optional<String> getText(final JsonObject object, final String memberName) {
        return object.getValue(memberName)
                .filter(JsonString.class::isInstance)
                .map(value -> ((JsonString) value).value());
    }
}
