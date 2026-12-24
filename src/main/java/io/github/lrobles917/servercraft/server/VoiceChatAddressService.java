package io.github.lrobles917.servercraft.server;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.settings.HostAndPort;

/**
 * Points Simple Voice Chat at the voice tunnel before every Start (#8). Its
 * {@code voice_host} tells each client where to send voice: the tunnel's public address,
 * not the server's. The tunnel's name is looked up to its <b>IPv4</b> address each time:
 * that is playit.gg's own advice, it follows playit if the address ever changes, and it
 * avoids Linux clients failing on the name's IPv6 address. With no voice tunnel set, the
 * value is cleared so players on this network connect directly. A pack without Simple
 * Voice Chat is left alone.
 *
 * <p>Under rootless Podman the config file belongs to the container's user, so when a
 * direct write is refused the file is written through {@code podman unshare cp}, which
 * keeps its owner and mode. Nothing here blocks a Start: callers report a failure as a
 * warning.
 */
public final class VoiceChatAddressService implements Service {

    /**
     * Simple Voice Chat's server config, inside the server's {@code /data}.
     */
    static final Path CONFIG_RELATIVE_PATH = Path.of("config", "voicechat", "voicechat-server.properties");

    private static final String VOICE_HOST_KEY = "voice_host";
    private static final Pattern VOICE_HOST_LINE_PATTERN = Pattern.compile("\\s*voice_host\\s*[=:].*");
    private static final Pattern IPV4_LITERAL_PATTERN =
            Pattern.compile("(?:25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])(?:\\.(?:25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])){3}");
    private static final Duration UNSHARE_TIMEOUT = Duration.ofSeconds(30);

    private final Path configFile;
    private final Path scratchDirectory;
    private final HostNameResolver hostNameResolver;
    private final CommandRunner commandRunner;
    private final String runtimeBinary;

    /**
     * @param hostPaths        where the server's files live
     * @param hostNameResolver looks up the tunnel's name
     * @param commandRunner    runs {@code podman unshare} when a direct write is refused
     * @param runtimeBinary    "podman", "docker", or "" when no runtime was found
     */
    public VoiceChatAddressService(
            final HostPaths hostPaths,
            final HostNameResolver hostNameResolver,
            final CommandRunner commandRunner,
            final String runtimeBinary) {
        Objects.requireNonNull(hostPaths, "hostPaths");
        this.configFile = hostPaths.getServerWorldDirectory().resolve(CONFIG_RELATIVE_PATH);
        this.scratchDirectory = hostPaths.serverDataDirectory();
        this.hostNameResolver = Objects.requireNonNull(hostNameResolver, "hostNameResolver");
        this.commandRunner = Objects.requireNonNull(commandRunner, "commandRunner");
        this.runtimeBinary = Objects.requireNonNull(runtimeBinary, "runtimeBinary");
    }

    /**
     * @param packHasVoiceChat   true when the server's pack includes Simple Voice Chat;
     *                           otherwise nothing is written
     * @param voiceTunnelAddress the voice tunnel's address with its port, or empty when
     *                           there is none
     * @return a line for the log saying what voice chat will use (blank when there is
     *         nothing to say), or a readable error; never throws
     */
    public OperationResult<String> applyVoiceTunnelAddress(
            final boolean packHasVoiceChat, final Optional<String> voiceTunnelAddress) {
        Objects.requireNonNull(voiceTunnelAddress, "voiceTunnelAddress");
        if (!packHasVoiceChat) {
            return OperationResult.success("");
        }
        final OperationResult<String> currentContentResult = readCurrentConfig();
        if (currentContentResult.isFailure()) {
            return currentContentResult;
        }
        final String currentContent = currentContentResult.getValue();
        final Optional<String> currentVoiceHost = findVoiceHost(currentContent);
        if (voiceTunnelAddress.isEmpty()) {
            if (currentVoiceHost.isEmpty() || currentVoiceHost.get().isEmpty()) {
                return OperationResult.success("");
            }
            return writeConfig(replaceVoiceHost(currentContent, ""))
                    .map(ignoredWrite -> "Voice chat tunnel removed: players on this network connect directly.");
        }
        final Optional<HostAndPort> tunnelAddress = HostAndPort.parse(voiceTunnelAddress.get());
        if (tunnelAddress.isEmpty()) {
            return OperationResult.failure(new UserFacingError(
                    "Voice chat address not set",
                    "\"" + voiceTunnelAddress.get() + "\" is not a name with a port.",
                    "",
                    "Fix the voice chat tunnel in Settings, e.g. name.tun.ply.gg:49253."));
        }
        final OperationResult<String> ipv4Result = findIpv4Address(tunnelAddress.get().host());
        if (ipv4Result.isFailure()) {
            return OperationResult.failure(ipv4Result.getError());
        }
        final String voiceHost = ipv4Result.getValue() + ":" + tunnelAddress.get().port();
        final String logLine = "Voice chat goes through " + tunnelAddress.get() + " (" + voiceHost + ").";
        if (currentVoiceHost.isPresent() && currentVoiceHost.get().equals(voiceHost)) {
            return OperationResult.success(logLine);
        }
        return writeConfig(replaceVoiceHost(currentContent, voiceHost)).map(ignoredWrite -> logLine);
    }

    /**
     * @param configContent the properties file's text
     * @return the {@code voice_host} value, or empty when the line is missing
     */
    static Optional<String> findVoiceHost(final String configContent) {
        return configContent.lines()
                .filter(line -> VOICE_HOST_LINE_PATTERN.matcher(line).matches())
                .map(line -> line.substring(line.indexOf(line.contains("=") ? '=' : ':') + 1).trim())
                .reduce((firstValue, laterValue) -> laterValue);
    }

    /**
     * @param configContent the properties file's text, possibly empty
     * @param voiceHost     the new value, or "" to clear it
     * @return the text with {@code voice_host} set, every other line untouched
     */
    static String replaceVoiceHost(final String configContent, final String voiceHost) {
        final String newLine = VOICE_HOST_KEY + "=" + voiceHost;
        final List<String> lines = new ArrayList<>(configContent.lines().toList());
        boolean isReplaced = false;
        for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
            if (VOICE_HOST_LINE_PATTERN.matcher(lines.get(lineIndex)).matches()) {
                lines.set(lineIndex, newLine);
                isReplaced = true;
            }
        }
        if (!isReplaced) {
            if (lines.isEmpty()) {
                lines.add("# Simple Voice Chat server config. ServerCraft sets voice_host at every Start.");
            }
            lines.add(newLine);
        }
        return String.join("\n", lines) + "\n";
    }

    private OperationResult<String> readCurrentConfig() {
        if (!Files.isRegularFile(configFile)) {
            return OperationResult.success("");
        }
        try {
            return OperationResult.success(Files.readString(configFile, StandardCharsets.UTF_8));
        } catch (final IOException | SecurityException readException) {
            return OperationResult.failure(new UserFacingError(
                    "Voice chat address not set",
                    "The voice chat config could not be read.",
                    readException.getClass().getSimpleName() + " at " + configFile,
                    "Check the permissions of the server's data folder."));
        }
    }

    private OperationResult<String> findIpv4Address(final String host) {
        if (IPV4_LITERAL_PATTERN.matcher(host).matches()) {
            return OperationResult.success(host);
        }
        final List<InetAddress> addresses;
        try {
            addresses = hostNameResolver.resolveHostName(host);
        } catch (final UnknownHostException | SecurityException lookupException) {
            return OperationResult.failure(new UserFacingError(
                    "Voice chat address not updated",
                    "The voice chat tunnel " + host + " could not be looked up.",
                    lookupException.toString(),
                    "Check the internet connection and the address in Settings. The previous address stays."));
        }
        return addresses.stream()
                .filter(address -> address instanceof Inet4Address)
                .map(InetAddress::getHostAddress)
                .findFirst()
                .map(OperationResult::success)
                .orElseGet(() -> OperationResult.failure(new UserFacingError(
                        "Voice chat address not updated",
                        "The voice chat tunnel " + host + " has no IPv4 address.",
                        "",
                        "Check the voice chat tunnel's address on playit.gg and in Settings.")));
    }

    private OperationResult<Void> writeConfig(final String newContent) {
        try {
            Files.createDirectories(configFile.getParent());
            Files.writeString(configFile, newContent, StandardCharsets.UTF_8);
            return OperationResult.success(null);
        } catch (final AccessDeniedException containerOwnedFile) {
            return writeThroughPodmanUnshare(newContent);
        } catch (final IOException | SecurityException writeException) {
            return OperationResult.failure(writeFailedError(writeException.toString()));
        }
    }

    /**
     * Rootless Podman maps the container's user to a host sub-UID, so only the user
     * namespace can write its files. {@code cp} onto an existing file keeps its owner,
     * mode and SELinux label; a new file is created as the container's root and the
     * image hands it to the server's user at its next start.
     */
    private OperationResult<Void> writeThroughPodmanUnshare(final String newContent) {
        if (!"podman".equals(runtimeBinary)) {
            return OperationResult.failure(writeFailedError("direct write refused; no Podman to write through"));
        }
        final Path temporaryFile = scratchDirectory.resolve("voicechat-server.properties.tmp");
        try {
            Files.createDirectories(scratchDirectory);
            Files.writeString(temporaryFile, newContent, StandardCharsets.UTF_8);
            if (!Files.isDirectory(configFile.getParent())) {
                final OperationResult<Void> mkdirResult = runUnshare(
                        List.of("mkdir", "-p", configFile.getParent().toString()));
                if (mkdirResult.isFailure()) {
                    return mkdirResult;
                }
            }
            return runUnshare(List.of("cp", temporaryFile.toString(), configFile.toString()));
        } catch (final IOException | SecurityException scratchException) {
            return OperationResult.failure(writeFailedError(scratchException.toString()));
        } finally {
            try {
                Files.deleteIfExists(temporaryFile);
            } catch (final IOException | SecurityException ignoredCleanup) {
                // A leftover scratch copy holds no secret; the next Start overwrites it.
            }
        }
    }

    private OperationResult<Void> runUnshare(final List<String> unshareArguments) {
        final List<String> command = new ArrayList<>(List.of("podman", "unshare"));
        command.addAll(unshareArguments);
        final OperationResult<CommandOutput> commandResult = commandRunner.run(UNSHARE_TIMEOUT, command);
        if (commandResult.isFailure()) {
            return OperationResult.failure(commandResult.getError());
        }
        if (commandResult.getValue().exitCode() != 0) {
            return OperationResult.failure(writeFailedError(
                    String.join(" ", command) + " exited with " + commandResult.getValue().exitCode()
                            + ": " + commandResult.getValue().output().trim()));
        }
        return OperationResult.success(null);
    }

    private UserFacingError writeFailedError(final String technicalDetail) {
        return new UserFacingError(
                "Voice chat address not set",
                "The voice chat config could not be written.",
                technicalDetail,
                "Voice chat may not connect for friends. Check the permissions of " + configFile.getParent() + ".");
    }
}
