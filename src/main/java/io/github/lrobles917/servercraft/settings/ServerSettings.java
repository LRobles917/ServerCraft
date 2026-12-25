package io.github.lrobles917.servercraft.settings;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One server definition, as the owner sets it in the setup screen (#5) and ServerCraft
 * turns into {@code compose.yaml} and {@code .env} (#4). The ports and the tunnel
 * addresses are the same for every saved server (#39): {@code ProfileStoreService} keeps
 * them in {@code host.json} and fills them in here. The pack itself is not in here: it
 * comes from the built-in pack plus the optional instance below, resolved by
 * {@code PackResolutionService}.
 *
 * @param instanceDirectory  the owner's CurseForge instance, whose added mods are picked
 *                           up; empty on a friend's machine
 * @param memoryGigabytes    the server heap, or empty for "auto" (the suggestion from
 *                           free RAM, #10)
 * @param worldType          the world type, only applied when the world is first created
 * @param gamePort          the host port for Minecraft, TCP
 * @param voicePort         the host port for Simple Voice Chat, UDP
 * @param motd              the message of the day shown in the server list
 * @param whitelistedPlayers player names the server admits (online mode is always on)
 * @param operators         player names with operator rights
 * @param difficulty        "peaceful", "easy", "normal" or "hard"; empty for what the pack's
 *                          own server.properties says (#41)
 * @param viewDistance      the server's view distance in chunks; empty for the pack's own
 * @param tunnelAddresses   where friends outside the owner's network join (#8); none
 *                          when only the owner's network can join
 */
public record ServerSettings(
        Optional<Path> instanceDirectory,
        Optional<Integer> memoryGigabytes,
        WorldType worldType,
        int gamePort,
        int voicePort,
        String motd,
        List<String> whitelistedPlayers,
        List<String> operators,
        Optional<String> difficulty,
        Optional<Integer> viewDistance,
        TunnelAddresses tunnelAddresses) {

    /**
     * The pack a fresh install starts with, for its default name in the server list.
     */
    private static final String DEFAULT_PACK_NAME = "Vault Hunters Third Edition Remastered";

    public ServerSettings {
        instanceDirectory = Objects.requireNonNull(instanceDirectory, "instanceDirectory");
        memoryGigabytes = Objects.requireNonNull(memoryGigabytes, "memoryGigabytes");
        worldType = Objects.requireNonNull(worldType, "worldType");
        motd = Objects.requireNonNull(motd, "motd");
        whitelistedPlayers = List.copyOf(whitelistedPlayers);
        operators = List.copyOf(operators);
        difficulty = Objects.requireNonNull(difficulty, "difficulty");
        viewDistance = Objects.requireNonNull(viewDistance, "viewDistance");
        tunnelAddresses = Objects.requireNonNull(tunnelAddresses, "tunnelAddresses");
    }

    /**
     * Settings without tunnel addresses: only the owner's network can join.
     *
     * @param instanceDirectory  the owner's CurseForge instance, or empty
     * @param memoryGigabytes    the server heap, or empty for "auto"
     * @param worldType          the world type
     * @param gamePort           the host port for Minecraft, TCP
     * @param voicePort          the host port for Simple Voice Chat, UDP
     * @param motd               the message of the day
     * @param whitelistedPlayers player names the server admits
     * @param operators          player names with operator rights
     * @param difficulty         "peaceful", "easy", "normal" or "hard", or empty for the pack's own
     * @param viewDistance       the server's view distance in chunks, or empty for the pack's own
     */
    public ServerSettings(
            final Optional<Path> instanceDirectory,
            final Optional<Integer> memoryGigabytes,
            final WorldType worldType,
            final int gamePort,
            final int voicePort,
            final String motd,
            final List<String> whitelistedPlayers,
            final List<String> operators,
            final Optional<String> difficulty,
            final Optional<Integer> viewDistance) {
        this(instanceDirectory, memoryGigabytes, worldType, gamePort, voicePort, motd,
                whitelistedPlayers, operators, difficulty, viewDistance, TunnelAddresses.none());
    }

    /**
     * @param chosenGigabytes the new heap, or empty for "auto"
     * @return a copy of these settings with only the memory changed
     */
    public ServerSettings withMemoryGigabytes(final Optional<Integer> chosenGigabytes) {
        return new ServerSettings(instanceDirectory, chosenGigabytes, worldType, gamePort, voicePort,
                motd, whitelistedPlayers, operators, difficulty, viewDistance, tunnelAddresses);
    }

    /**
     * What another server on the same machine starts from (#39): this one's players, ports
     * and tunnel addresses, and otherwise the defaults.
     *
     * @param newInstanceDirectory the instance the new server's pack comes from, or empty
     * @param newMotd              the name in the server list
     * @param newWorldType         the world type
     * @return the new server's settings
     */
    public ServerSettings createSettingsForNewServer(
            final Optional<Path> newInstanceDirectory, final String newMotd, final WorldType newWorldType) {
        return new ServerSettings(newInstanceDirectory, Optional.empty(), newWorldType, gamePort, voicePort,
                newMotd, whitelistedPlayers, operators, defaultSettings().difficulty, defaultSettings().viewDistance,
                tunnelAddresses);
    }

    /**
     * @return a copy of these settings where the pack's own server.properties decides the
     *         difficulty and the view distance
     */
    public ServerSettings withPackDefaults() {
        return new ServerSettings(instanceDirectory, memoryGigabytes, worldType, gamePort, voicePort,
                motd, whitelistedPlayers, operators, Optional.empty(), Optional.empty(), tunnelAddresses);
    }

    /**
     * @return a copy of these settings with the difficulty and view distance ServerCraft
     *         gives its built-in pack
     */
    public ServerSettings withBuiltInPackDefaults() {
        return new ServerSettings(instanceDirectory, memoryGigabytes, worldType, gamePort, voicePort,
                motd, whitelistedPlayers, operators, defaultSettings().difficulty, defaultSettings().viewDistance,
                tunnelAddresses);
    }

    /**
     * @param newMotd the name in the server list
     * @return a copy of these settings with only that name changed
     */
    public ServerSettings withMotd(final String newMotd) {
        return new ServerSettings(instanceDirectory, memoryGigabytes, worldType, gamePort, voicePort,
                newMotd, whitelistedPlayers, operators, difficulty, viewDistance, tunnelAddresses);
    }

    /**
     * @param packName the server's pack
     * @return the name in the server list for a server nobody has named, e.g.
     *         "A Vault Hunters Third Edition Remastered server"
     */
    public static String createDefaultMotd(final String packName) {
        Objects.requireNonNull(packName, "packName");
        final boolean startsWithVowel = !packName.isEmpty() && "AEIOUaeiou".indexOf(packName.charAt(0)) >= 0;
        return (startsWithVowel ? "An " : "A ") + packName + " server";
    }

    /**
     * @return the settings a fresh install starts from: Sky Vaults, standard ports, auto
     *         memory, no instance, no players yet
     */
    public static ServerSettings defaultSettings() {
        return new ServerSettings(
                Optional.empty(),
                Optional.empty(),
                WorldType.SKY_VAULTS,
                25565,
                24454,
                createDefaultMotd(DEFAULT_PACK_NAME),
                List.of(),
                List.of(),
                Optional.of("normal"),
                Optional.of(10));
    }
}
