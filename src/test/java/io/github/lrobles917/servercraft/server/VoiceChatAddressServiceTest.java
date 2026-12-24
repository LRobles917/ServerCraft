package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link VoiceChatAddressService}: before every Start, {@code voice_host} points at the
 * voice tunnel's IPv4 address, every other line of the config stays as it was, and a
 * container-owned file is written through {@code podman unshare}.
 */
class VoiceChatAddressServiceTest {

    private static final String VOICE_TUNNEL = "edu-imported.tun.ply.gg:49253";

    /** What Simple Voice Chat writes on its first start, trimmed. */
    private static final String MOD_WRITTEN_CONFIG = """
            # Simple Voice Chat server config v1.18.2-2.6.16
            port=24454
            bind_address=
            max_voice_distance=48.0
            voice_host=
            allow_recording=true
            """;

    /** Answers like playit's DNS: the IPv6 address first, then the IPv4 one. */
    private static final HostNameResolver PLAYIT_LIKE_RESOLVER = hostName -> List.of(
            InetAddress.getByName("2602:fbaf:800::da"), InetAddress.getByName("147.185.221.218"));

    private static final CommandRunner NO_COMMANDS = (timeout, command) -> {
        throw new AssertionError("no command expected, got " + command);
    };

    private static Path configFileIn(final Path dataDirectory) {
        return dataDirectory.resolve("data").resolve(VoiceChatAddressService.CONFIG_RELATIVE_PATH);
    }

    private static Path writeConfig(final Path dataDirectory, final String content) throws IOException {
        final Path configFile = configFileIn(dataDirectory);
        Files.createDirectories(configFile.getParent());
        Files.writeString(configFile, content);
        return configFile;
    }

    private static VoiceChatAddressService serviceAt(
            final Path dataDirectory, final HostNameResolver resolver, final CommandRunner commandRunner,
            final String runtimeBinary) {
        return new VoiceChatAddressService(
                new HostPaths(
                        dataDirectory, dataDirectory.resolve("cache"), dataDirectory.resolve("data")), resolver, commandRunner, runtimeBinary);
    }

    @Test
    void theTunnelNameBecomesItsIpv4AddressAndOtherLinesStay(@TempDir final Path dataDirectory)
            throws IOException {
        final Path configFile = writeConfig(dataDirectory, MOD_WRITTEN_CONFIG);

        final OperationResult<String> applyResult = serviceAt(dataDirectory, PLAYIT_LIKE_RESOLVER, NO_COMMANDS, "podman")
                .applyVoiceTunnelAddress(true, Optional.of(VOICE_TUNNEL));

        assertTrue(applyResult.isSuccess(), () -> applyResult.getError().toString());
        assertEquals("Voice chat goes through edu-imported.tun.ply.gg:49253 (147.185.221.218:49253).",
                applyResult.getValue());
        assertEquals(MOD_WRITTEN_CONFIG.replace("voice_host=\n", "voice_host=147.185.221.218:49253\n"),
                Files.readString(configFile));
    }

    @Test
    void aMissingVoiceHostLineIsAdded(@TempDir final Path dataDirectory) throws IOException {
        final Path configFile = writeConfig(dataDirectory, "port=24454\nbind_address=\n");

        assertTrue(serviceAt(dataDirectory, PLAYIT_LIKE_RESOLVER, NO_COMMANDS, "podman")
                .applyVoiceTunnelAddress(true, Optional.of(VOICE_TUNNEL)).isSuccess());

        assertEquals("port=24454\nbind_address=\nvoice_host=147.185.221.218:49253\n", Files.readString(configFile));
    }

    @Test
    void beforeTheFirstStartTheConfigIsCreated(@TempDir final Path dataDirectory) throws IOException {
        assertTrue(serviceAt(dataDirectory, PLAYIT_LIKE_RESOLVER, NO_COMMANDS, "podman")
                .applyVoiceTunnelAddress(true, Optional.of(VOICE_TUNNEL)).isSuccess());

        assertEquals(Optional.of("147.185.221.218:49253"),
                VoiceChatAddressService.findVoiceHost(Files.readString(configFileIn(dataDirectory))));
    }

    @Test
    void anIpv4AddressIsUsedAsTypedWithoutALookup(@TempDir final Path dataDirectory) throws IOException {
        final Path configFile = writeConfig(dataDirectory, MOD_WRITTEN_CONFIG);
        final HostNameResolver failingResolver = hostName -> {
            throw new AssertionError("no lookup expected for " + hostName);
        };

        assertTrue(serviceAt(dataDirectory, failingResolver, NO_COMMANDS, "podman")
                .applyVoiceTunnelAddress(true, Optional.of("147.185.221.218:49253")).isSuccess());

        assertTrue(Files.readString(configFile).contains("voice_host=147.185.221.218:49253\n"));
    }

    @Test
    void anAddressAlreadySetIsNotWrittenAgain(@TempDir final Path dataDirectory) throws IOException {
        final Path configFile = writeConfig(dataDirectory,
                MOD_WRITTEN_CONFIG.replace("voice_host=\n", "voice_host=147.185.221.218:49253\n"));
        // Read-only and no runtime to write through: any write attempt would fail.
        Files.setPosixFilePermissions(configFile, PosixFilePermissions.fromString("r--r--r--"));

        final OperationResult<String> applyResult = serviceAt(dataDirectory, PLAYIT_LIKE_RESOLVER, NO_COMMANDS, "")
                .applyVoiceTunnelAddress(true, Optional.of(VOICE_TUNNEL));

        assertTrue(applyResult.isSuccess(), () -> applyResult.getError().toString());
    }

    @Test
    void withoutAVoiceTunnelTheAddressIsCleared(@TempDir final Path dataDirectory) throws IOException {
        final Path configFile = writeConfig(dataDirectory,
                MOD_WRITTEN_CONFIG.replace("voice_host=\n", "voice_host=147.185.221.218:49253\n"));

        final OperationResult<String> applyResult = serviceAt(dataDirectory, PLAYIT_LIKE_RESOLVER, NO_COMMANDS, "podman")
                .applyVoiceTunnelAddress(true, Optional.empty());

        assertTrue(applyResult.isSuccess());
        assertEquals(MOD_WRITTEN_CONFIG, Files.readString(configFile));
    }

    @Test
    void withoutAVoiceTunnelOrAConfigNothingHappens(@TempDir final Path dataDirectory) {
        final OperationResult<String> applyResult = serviceAt(dataDirectory, PLAYIT_LIKE_RESOLVER, NO_COMMANDS, "podman")
                .applyVoiceTunnelAddress(true, Optional.empty());

        assertTrue(applyResult.isSuccess());
        assertEquals("", applyResult.getValue());
        assertFalse(Files.exists(configFileIn(dataDirectory)));
    }

    @Test
    void aFailedLookupKeepsThePreviousAddress(@TempDir final Path dataDirectory) throws IOException {
        final String previousConfig = MOD_WRITTEN_CONFIG.replace("voice_host=\n", "voice_host=147.185.221.218:49253\n");
        final Path configFile = writeConfig(dataDirectory, previousConfig);
        final HostNameResolver offlineResolver = hostName -> {
            throw new UnknownHostException(hostName);
        };

        final OperationResult<String> applyResult = serviceAt(dataDirectory, offlineResolver, NO_COMMANDS, "podman")
                .applyVoiceTunnelAddress(true, Optional.of(VOICE_TUNNEL));

        assertTrue(applyResult.isFailure());
        assertEquals("Voice chat address not updated", applyResult.getError().getErrorTitle());
        assertEquals(previousConfig, Files.readString(configFile));
    }

    @Test
    void aNameWithOnlyAnIpv6AddressIsRefused(@TempDir final Path dataDirectory) throws IOException {
        writeConfig(dataDirectory, MOD_WRITTEN_CONFIG);
        final HostNameResolver ipv6OnlyResolver = hostName -> List.of(InetAddress.getByName("2602:fbaf:800::da"));

        final OperationResult<String> applyResult = serviceAt(dataDirectory, ipv6OnlyResolver, NO_COMMANDS, "podman")
                .applyVoiceTunnelAddress(true, Optional.of(VOICE_TUNNEL));

        assertTrue(applyResult.isFailure());
        assertTrue(applyResult.getError().getErrorTitle().contains("not updated"));
    }

    @Test
    void aContainerOwnedConfigIsWrittenThroughPodmanUnshare(@TempDir final Path dataDirectory) throws IOException {
        final Path configFile = writeConfig(dataDirectory, MOD_WRITTEN_CONFIG);
        Files.setPosixFilePermissions(configFile, PosixFilePermissions.fromString("r--r--r--"));
        final List<List<String>> commandsRun = new ArrayList<>();
        // Stands in for the user namespace: there, the owner may write the file.
        final CommandRunner unshareRunner = (timeout, command) -> {
            commandsRun.add(command);
            try {
                Files.setPosixFilePermissions(configFile, PosixFilePermissions.fromString("rw-r--r--"));
                Files.copy(Path.of(command.get(3)), Path.of(command.get(4)),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return OperationResult.success(new CommandOutput(0, ""));
            } catch (final IOException copyFailure) {
                return OperationResult.success(new CommandOutput(1, copyFailure.toString()));
            }
        };

        final OperationResult<String> applyResult = serviceAt(dataDirectory, PLAYIT_LIKE_RESOLVER, unshareRunner, "podman")
                .applyVoiceTunnelAddress(true, Optional.of(VOICE_TUNNEL));

        assertTrue(applyResult.isSuccess(), () -> applyResult.getError().toString());
        assertEquals(1, commandsRun.size());
        assertEquals(List.of("podman", "unshare", "cp"), commandsRun.getFirst().subList(0, 3));
        assertEquals(configFile.toString(), commandsRun.getFirst().get(4));
        assertTrue(Files.readString(configFile).contains("voice_host=147.185.221.218:49253\n"));
        assertFalse(Files.exists(dataDirectory.resolve("voicechat-server.properties.tmp")), "scratch copy removed");
    }

    @Test
    void aContainerOwnedConfigWithoutPodmanIsAReadableError(@TempDir final Path dataDirectory) throws IOException {
        final Path configFile = writeConfig(dataDirectory, MOD_WRITTEN_CONFIG);
        Files.setPosixFilePermissions(configFile, PosixFilePermissions.fromString("r--r--r--"));

        final OperationResult<String> applyResult = serviceAt(dataDirectory, PLAYIT_LIKE_RESOLVER, NO_COMMANDS, "docker")
                .applyVoiceTunnelAddress(true, Optional.of(VOICE_TUNNEL));

        assertTrue(applyResult.isFailure());
        assertEquals("Voice chat address not set", applyResult.getError().getErrorTitle());
    }

    @Test
    void aPackWithoutVoiceChatGetsNoVoiceConfig(@TempDir final Path dataDirectory) {
        final HostNameResolver noLookups = hostName -> {
            throw new AssertionError("no lookup expected, got " + hostName);
        };

        final OperationResult<String> applyResult = serviceAt(dataDirectory, noLookups, NO_COMMANDS, "podman")
                .applyVoiceTunnelAddress(false, Optional.of(VOICE_TUNNEL));

        assertTrue(applyResult.isSuccess());
        assertEquals("", applyResult.getValue());
        assertFalse(Files.exists(configFileIn(dataDirectory)));
    }
}
