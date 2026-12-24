package io.github.lrobles917.servercraft.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
import io.github.lrobles917.servercraft.json.JsonNull;
import io.github.lrobles917.servercraft.json.JsonNumber;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;
import io.github.lrobles917.servercraft.json.JsonValue;
import io.github.lrobles917.servercraft.json.JsonWriter;

/**
 * Reads and writes {@code server.json} in the config directory — the settings the setup
 * screen (#5) edits and the Compose writer (#4) consumes. A missing file means "not set
 * up yet" and yields the defaults, never an error; a corrupt or invalid file is a
 * readable error so the owner can fix it instead of losing their choices.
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
        final JsonValue documentRoot;
        try {
            documentRoot = JsonParser.parse(Files.readString(settingsFile, StandardCharsets.UTF_8));
        } catch (final JsonSyntaxException syntaxException) {
            return OperationResult.failure(corruptSettingsError(syntaxException.getMessage()));
        } catch (final IOException | SecurityException readException) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(readException));
        }
        if (!(documentRoot instanceof JsonObject rootObject)) {
            return OperationResult.failure(corruptSettingsError("the file is not a JSON object"));
        }
        return fromJsonObject(rootObject);
    }

    /**
     * Writes the settings file atomically: the new content lands in a temporary file
     * that then replaces {@code server.json}, so a crash halfway cannot corrupt it.
     *
     * @param settingsFile the {@code server.json} to write
     * @param settings     the settings to store
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> writeSettings(final Path settingsFile, final ServerSettings settings) {
        Objects.requireNonNull(settingsFile, "settingsFile");
        Objects.requireNonNull(settings, "settings");
        final Optional<String> validationProblem = validate(settings);
        if (validationProblem.isPresent()) {
            return OperationResult.failure(invalidSettingsError(validationProblem.get()));
        }
        try {
            final Path temporaryFile = settingsFile.resolveSibling(settingsFile.getFileName() + ".tmp");
            Files.createDirectories(settingsFile.toAbsolutePath().getParent());
            Files.writeString(
                    temporaryFile,
                    JsonWriter.write(toJsonObject(settings)) + "\n",
                    StandardCharsets.UTF_8);
            Files.move(temporaryFile, settingsFile, StandardCopyOption.REPLACE_EXISTING);
            return OperationResult.success(null);
        } catch (final IOException | SecurityException writeException) {
            return OperationResult.failure(new UserFacingError(
                    "Settings could not be saved",
                    "ServerCraft could not write the settings file.",
                    writeException.toString(),
                    "Check the permissions of the config folder, then save again."));
        }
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
        if (settings.viewDistance() < 2 || settings.viewDistance() > 32) {
            return Optional.of("viewDistance must be between 2 and 32 chunks");
        }
        if (!DIFFICULTIES.contains(settings.difficulty())) {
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

    private static OperationResult<ServerSettings> fromJsonObject(final JsonObject rootObject) {
        try {
            final Optional<Path> instanceDirectory =
                    optionalString(rootObject, "instanceDirectory").map(Path::of);
            final Optional<Integer> memoryGigabytes = optionalInt(rootObject, "memoryGigabytes");
            final Optional<WorldType> worldType =
                    optionalString(rootObject, "worldType").flatMap(WorldType::parse);
            if (worldType.isEmpty()) {
                return OperationResult.failure(invalidSettingsError(
                        "worldType must be sky_vaults, normal, flat, large_biomes, amplified"
                                + " or a world type ID like mod:type"));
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
                    requireString(rootObject, "difficulty"),
                    requireInt(rootObject, "viewDistance"),
                    // Absent in files from before #8: no tunnel, which is what they meant.
                    new TunnelAddresses(
                            optionalString(rootObject, "gameTunnelAddress"),
                            optionalString(rootObject, "voiceTunnelAddress")));
            final Optional<String> validationProblem = validate(settings);
            if (validationProblem.isPresent()) {
                return OperationResult.failure(invalidSettingsError(validationProblem.get()));
            }
            return OperationResult.success(settings);
        } catch (final MissingValueException missingValue) {
            return OperationResult.failure(invalidSettingsError(missingValue.getMessage()));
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
        members.put("difficulty", new JsonString(settings.difficulty()));
        members.put("viewDistance", new JsonNumber(String.valueOf(settings.viewDistance())));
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

    private static UserFacingError corruptSettingsError(final String detail) {
        return new UserFacingError(
                "Settings could not be read",
                "server.json is not valid JSON.",
                detail,
                "Fix it by hand, or delete it to fall back to the defaults.");
    }

    private static UserFacingError invalidSettingsError(final String problem) {
        return new UserFacingError(
                "Settings are not valid",
                problem,
                "",
                "Fix server.json by hand, or change the value in ServerCraft and save again.");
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
