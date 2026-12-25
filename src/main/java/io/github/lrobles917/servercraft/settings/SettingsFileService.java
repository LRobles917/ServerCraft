package io.github.lrobles917.servercraft.settings;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonArray;
import io.github.lrobles917.servercraft.json.JsonFileService;
import io.github.lrobles917.servercraft.json.JsonNull;
import io.github.lrobles917.servercraft.json.JsonNumber;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonValue;

/**
 * Turns a server's settings into JSON and back, and says what is wrong with them. It also
 * reads {@code server.json}, the single file ServerCraft kept before it could hold several
 * servers (#39); {@code ProfileStoreService} turns that file into the first profile.
 */
public final class SettingsFileService implements Service {

    /**
     * A Minecraft Java account name: 3 to 16 letters, digits or underscores. Whitelist
     * and operator names must match it, since they are sent to the server's console.
     */
    public static final Pattern PLAYER_NAME_PATTERN = Pattern.compile("[A-Za-z0-9_]{3,16}");

    /**
     * The difficulties Minecraft accepts.
     */
    static final Set<String> DIFFICULTIES = Set.of("peaceful", "easy", "normal", "hard");

    private final JsonFileService jsonFileService = new JsonFileService();

    /**
     * Reads the settings file.
     *
     * @param settingsFile the {@code server.json} to read
     * @return the settings — the defaults when the file does not exist yet — or a
     *         readable error
     */
    public OperationResult<ServerSettings> readSettings(final Path settingsFile) {
        Objects.requireNonNull(settingsFile, "settingsFile");
        if (!Files.isRegularFile(settingsFile)) {
            return OperationResult.success(ServerSettings.defaultSettings());
        }
        return jsonFileService.readObject(settingsFile)
                .flatMap(rootObject -> createSettings(rootObject, settingsFile.toString()));
    }

    /**
     * @param rootObject      every setting, by the name it has in the settings files
     * @param fileDescription the file or files it came from, named in an error
     * @return the settings, or a readable error saying which value is wrong
     */
    public OperationResult<ServerSettings> createSettings(
            final JsonObject rootObject, final String fileDescription) {
        Objects.requireNonNull(rootObject, "rootObject");
        Objects.requireNonNull(fileDescription, "fileDescription");
        return fromJsonObject(rootObject, fileDescription);
    }

    /**
     * @param settings the settings to store
     * @return every setting by its name in the settings files, or a readable error when a
     *         value isn't valid, so nothing invalid is ever written
     */
    public OperationResult<JsonObject> createJsonObject(final ServerSettings settings) {
        Objects.requireNonNull(settings, "settings");
        return validate(settings)
                .map(problem -> OperationResult.<JsonObject>failure(new UserFacingError(
                        "Settings are not valid", problem, "", "Change the value, then save again.")))
                .orElseGet(() -> OperationResult.success(toJsonObject(settings)));
    }

    /**
     * @param settings the settings to check
     * @return the first problem found, or empty when the settings are valid
     */
    static Optional<String> validate(final ServerSettings settings) {
        if (settings.gamePort() < 1 || settings.gamePort() > 65535) {
            return Optional.of("gamePort must be between 1 and 65535");
        }
        if (settings.voicePort() < 1 || settings.voicePort() > 65535) {
            return Optional.of("voicePort must be between 1 and 65535");
        }
        if (settings.gamePort() == settings.voicePort()) {
            return Optional.of("gamePort and voicePort must differ");
        }
        if (settings.viewDistance().filter(distance -> distance < 2 || distance > 32).isPresent()) {
            return Optional.of("viewDistance must be between 2 and 32 chunks");
        }
        if (settings.difficulty().filter(difficulty -> !DIFFICULTIES.contains(difficulty)).isPresent()) {
            return Optional.of("difficulty must be one of " + DIFFICULTIES);
        }
        if (settings.motd().isBlank()) {
            return Optional.of("motd must not be empty");
        }
        final Optional<String> invalidPlayerName = Stream.concat(
                settings.whitelistedPlayers().stream(), settings.operators().stream())
                .filter(playerName -> !PLAYER_NAME_PATTERN.matcher(playerName).matches())
                .findFirst();
        if (invalidPlayerName.isPresent()) {
            return Optional.of("\"" + invalidPlayerName.get() + "\" is not a Minecraft name:"
                    + " use 3 to 16 letters, digits or _");
        }
        if (settings.memoryGigabytes().isPresent()
                && (settings.memoryGigabytes().get() < 1
                        || settings.memoryGigabytes().get() > MemoryAllocationService.LARGEST_ALLOWED_GIGABYTES)) {
            return Optional.of("memoryGigabytes must be between 1 and "
                    + MemoryAllocationService.LARGEST_ALLOWED_GIGABYTES + " when it is set");
        }
        final Optional<String> gameAddress = settings.tunnelAddresses().gameAddress();
        if (gameAddress.isPresent() && !isGameAddress(gameAddress.get())) {
            return Optional.of("\"" + gameAddress.get() + "\" is not an address friends can type:"
                    + " use a name like name.tun.ply.gg, optionally with :port");
        }
        final Optional<String> voiceAddress = settings.tunnelAddresses().voiceAddress();
        if (voiceAddress.isPresent() && HostAndPort.parse(voiceAddress.get()).isEmpty()) {
            return Optional.of("\"" + voiceAddress.get() + "\" is not a voice chat address:"
                    + " use the tunnel's name and port, like name.tun.ply.gg:49253");
        }
        return Optional.empty();
    }

    /**
     * @param addressText what the owner typed as the address friends use
     * @return true for a host name, or a host name with a port
     */
    static boolean isGameAddress(final String addressText) {
        return HostAndPort.HOST_NAME_PATTERN.matcher(addressText).matches()
                || HostAndPort.parse(addressText).isPresent();
    }

    private static OperationResult<ServerSettings> fromJsonObject(
            final JsonObject rootObject, final String fileDescription) {
        try {
            final Optional<Path> instanceDirectory =
                    optionalString(rootObject, "instanceDirectory").map(Path::of);
            final Optional<Integer> memoryGigabytes = optionalInt(rootObject, "memoryGigabytes");
            final Optional<WorldType> worldType =
                    optionalString(rootObject, "worldType").flatMap(WorldType::parse);
            if (worldType.isEmpty()) {
                return OperationResult.failure(invalidSettingsError(
                        "worldType must be pack, sky_vaults, normal, flat, large_biomes, amplified"
                                + " or a world type ID like mod:type", fileDescription));
            }
            final ServerSettings settings = new ServerSettings(
                    instanceDirectory,
                    memoryGigabytes,
                    worldType.get(),
                    requireInt(rootObject, "gamePort"),
                    requireInt(rootObject, "voicePort"),
                    requireString(rootObject, "motd"),
                    requireStringList(rootObject, "whitelistedPlayers"),
                    requireStringList(rootObject, "operators"),
                    optionalString(rootObject, "difficulty"),
                    optionalInt(rootObject, "viewDistance"),
                    // Absent in files from before #8: no tunnel, which is what they meant.
                    new TunnelAddresses(
                            optionalString(rootObject, "gameTunnelAddress"),
                            optionalString(rootObject, "voiceTunnelAddress")));
            final Optional<String> validationProblem = validate(settings);
            if (validationProblem.isPresent()) {
                return OperationResult.failure(invalidSettingsError(validationProblem.get(), fileDescription));
            }
            return OperationResult.success(settings);
        } catch (final MissingValueException missingValue) {
            return OperationResult.failure(invalidSettingsError(missingValue.getMessage(), fileDescription));
        }
    }

    private static JsonObject toJsonObject(final ServerSettings settings) {
        final Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("instanceDirectory", settings.instanceDirectory()
                .<JsonValue>map(path -> new JsonString(path.toString()))
                .orElse(new JsonNull()));
        members.put("memoryGigabytes", settings.memoryGigabytes()
                .<JsonValue>map(gigabytes -> new JsonNumber(String.valueOf(gigabytes)))
                .orElse(new JsonNull()));
        members.put("worldType", new JsonString(settings.worldType().settingsName()));
        members.put("gamePort", new JsonNumber(String.valueOf(settings.gamePort())));
        members.put("voicePort", new JsonNumber(String.valueOf(settings.voicePort())));
        members.put("motd", new JsonString(settings.motd()));
        members.put("whitelistedPlayers", stringListToJson(settings.whitelistedPlayers()));
        members.put("operators", stringListToJson(settings.operators()));
        members.put("difficulty", settings.difficulty()
                .<JsonValue>map(JsonString::new)
                .orElse(new JsonNull()));
        members.put("viewDistance", settings.viewDistance()
                .<JsonValue>map(distance -> new JsonNumber(String.valueOf(distance)))
                .orElse(new JsonNull()));
        members.put("gameTunnelAddress", settings.tunnelAddresses().gameAddress()
                .<JsonValue>map(JsonString::new)
                .orElse(new JsonNull()));
        members.put("voiceTunnelAddress", settings.tunnelAddresses().voiceAddress()
                .<JsonValue>map(JsonString::new)
                .orElse(new JsonNull()));
        return new JsonObject(members);
    }

    private static JsonArray stringListToJson(final List<String> values) {
        return new JsonArray(values.stream().<JsonValue>map(JsonString::new).toList());
    }

    private static int requireInt(final JsonObject object, final String name) {
        return optionalInt(object, name).orElseThrow(() -> missing("number '" + name + "'"));
    }

    private static String requireString(final JsonObject object, final String name) {
        return optionalString(object, name).orElseThrow(() -> missing("string '" + name + "'"));
    }

    private static List<String> requireStringList(final JsonObject object, final String name) {
        final JsonValue listValue = object.getValue(name)
                .orElseThrow(() -> missing("array '" + name + "'"));
        if (!(listValue instanceof JsonArray listArray)) {
            throw missing("array '" + name + "'");
        }
        final List<String> values = new ArrayList<>();
        for (final JsonValue element : listArray.values()) {
            if (!(element instanceof JsonString elementString)) {
                throw missing("array '" + name + "' of strings");
            }
            values.add(elementString.value());
        }
        return values;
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

    private static UserFacingError invalidSettingsError(final String problem, final String fileDescription) {
        return new UserFacingError(
                "Settings are not valid",
                problem + " (in " + fileDescription + ").",
                "",
                "Fix the file by hand, then try again.");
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
