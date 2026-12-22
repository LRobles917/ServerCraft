package io.github.lrobles917.servercraft.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.json.JsonArray;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;
import io.github.lrobles917.servercraft.json.JsonValue;
import io.github.lrobles917.servercraft.settings.SettingsFileService;

/**
 * Keeps the running server's whitelist and operators in step with the launcher's
 * settings, which are the source of truth: names on the launcher's lists are added,
 * names the server has but the lists do not are removed. The server's current lists
 * are read from {@code whitelist.json} and {@code ops.json} in its world folder; the
 * changes go through the console, so they apply at once without a restart.
 */
public final class PlayerListSyncService implements Service {

    private final Path serverWorldDirectory;
    private final Function<String, OperationResult<String>> consoleCommandSender;

    /**
     * @param serverWorldDirectory the folder the container mounts as {@code /data}
     * @param consoleCommandSender sends one console command and returns its answer,
     *                             normally {@code ContainerCommandService::sendConsoleCommand}
     */
    public PlayerListSyncService(
            final Path serverWorldDirectory,
            final Function<String, OperationResult<String>> consoleCommandSender) {
        this.serverWorldDirectory = Objects.requireNonNull(serverWorldDirectory, "serverWorldDirectory");
        this.consoleCommandSender = Objects.requireNonNull(consoleCommandSender, "consoleCommandSender");
    }

    /**
     * Brings the server's whitelist and operators in line with the launcher's lists.
     *
     * @param whitelistedPlayers the launcher's whitelist
     * @param operators          the launcher's operators
     * @return one line per command sent with the server's answer (empty when the server
     *         already matched), or a readable error; nothing is sent if the server's
     *         lists cannot be read; never throws
     */
    public OperationResult<List<String>> syncPlayerLists(
            final List<String> whitelistedPlayers, final List<String> operators) {
        Objects.requireNonNull(whitelistedPlayers, "whitelistedPlayers");
        Objects.requireNonNull(operators, "operators");
        final OperationResult<List<String>> serverWhitelist = readServerPlayerNames("whitelist.json");
        if (serverWhitelist.isFailure()) {
            return OperationResult.failure(serverWhitelist.getError());
        }
        final OperationResult<List<String>> serverOperators = readServerPlayerNames("ops.json");
        if (serverOperators.isFailure()) {
            return OperationResult.failure(serverOperators.getError());
        }
        final List<String> syncCommands = planSyncCommands(
                whitelistedPlayers, operators, serverWhitelist.getValue(), serverOperators.getValue());
        final List<String> commandReports = new ArrayList<>();
        for (final String syncCommand : syncCommands) {
            final OperationResult<String> answer = consoleCommandSender.apply(syncCommand);
            if (answer.isFailure()) {
                return OperationResult.failure(answer.getError());
            }
            commandReports.add(syncCommand + ": " + answer.getValue());
        }
        return OperationResult.success(List.copyOf(commandReports));
    }

    /**
     * Works out the console commands that turn the server's lists into the launcher's.
     * Names compare without case, as Minecraft's do; names that are not valid account
     * names are left out rather than sent to the console.
     *
     * @param whitelistedPlayers the launcher's whitelist
     * @param operators          the launcher's operators
     * @param serverWhitelist    who the server has whitelisted now
     * @param serverOperators    who the server has as operators now
     * @return the commands in order: whitelist adds, whitelist removes, ops, deops
     */
    public static List<String> planSyncCommands(
            final List<String> whitelistedPlayers,
            final List<String> operators,
            final List<String> serverWhitelist,
            final List<String> serverOperators) {
        final List<String> syncCommands = new ArrayList<>();
        addDifferenceCommands(whitelistedPlayers, serverWhitelist, "whitelist add ", "whitelist remove ", syncCommands);
        addDifferenceCommands(operators, serverOperators, "op ", "deop ", syncCommands);
        return List.copyOf(syncCommands);
    }

    private static void addDifferenceCommands(
            final List<String> wantedNames,
            final List<String> currentNames,
            final String addCommand,
            final String removeCommand,
            final List<String> syncCommands) {
        final Map<String, String> wantedByKey = indexValidNames(wantedNames);
        final Map<String, String> currentByKey = indexValidNames(currentNames);
        final Set<String> currentKeys = currentByKey.keySet();
        wantedByKey.forEach((nameKey, wantedName) -> {
            if (!currentKeys.contains(nameKey)) {
                syncCommands.add(addCommand + wantedName);
            }
        });
        currentByKey.forEach((nameKey, currentName) -> {
            if (!wantedByKey.containsKey(nameKey)) {
                syncCommands.add(removeCommand + currentName);
            }
        });
    }

    private static Map<String, String> indexValidNames(final List<String> playerNames) {
        return playerNames.stream()
                .map(String::trim)
                .filter(playerName -> SettingsFileService.PLAYER_NAME_PATTERN.matcher(playerName).matches())
                .collect(Collectors.toMap(
                        playerName -> playerName.toLowerCase(Locale.ROOT),
                        playerName -> playerName,
                        (firstName, ignoredDuplicate) -> firstName,
                        LinkedHashMap::new));
    }

    private OperationResult<List<String>> readServerPlayerNames(final String fileName) {
        final Path listFile = serverWorldDirectory.resolve(fileName);
        try {
            if (!Files.isRegularFile(listFile)) {
                return OperationResult.success(List.of());
            }
            final JsonValue documentRoot = JsonParser.parse(Files.readString(listFile, StandardCharsets.UTF_8));
            if (!(documentRoot instanceof JsonArray entries)) {
                return OperationResult.failure(unreadableListError(listFile, "it is not a JSON list"));
            }
            final List<String> playerNames = new ArrayList<>();
            for (final JsonValue entry : entries.values()) {
                if (entry instanceof JsonObject entryObject) {
                    entryObject.getValue("name")
                            .filter(JsonString.class::isInstance)
                            .map(nameValue -> ((JsonString) nameValue).value())
                            .ifPresent(playerNames::add);
                }
            }
            return OperationResult.success(List.copyOf(playerNames));
        } catch (final IOException | SecurityException | JsonSyntaxException readException) {
            return OperationResult.failure(unreadableListError(listFile, readException.getMessage()));
        }
    }

    private static UserFacingError unreadableListError(final Path listFile, final String reason) {
        return new UserFacingError(
                "Whitelist not synced",
                "ServerCraft could not read the server's " + listFile.getFileName()
                        + ", so it changed nothing.",
                listFile + ": " + reason,
                "Use the console to check the list (whitelist list), or restart the server and try again.");
    }
}
