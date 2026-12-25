package io.github.lrobles917.servercraft.compose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.pack.BuiltInPackSource;
import io.github.lrobles917.servercraft.pack.ModLoader;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.pack.ServerFiles;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryGuidance;
import io.github.lrobles917.servercraft.settings.MemorySource;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ComposeWriterService}: the generated compose.yaml is exactly Route A from the
 * spike, with the per-OS mount options the caller chose. Golden files on two shapes:
 * a Linux host (SELinux labels) and a non-Linux host (no labels).
 */
class ComposeWriterServiceTest {

    private static final HostPaths LINUX_PATHS = new HostPaths(
            Path.of("/home/owner/.local/share/servercraft"),
            Path.of("/home/owner/.cache/servercraft"),
            Path.of("/home/owner/.local/share/servercraft/data"));

    private static ResolvedPack builtInPack() {
        final PackDefinition definition = BuiltInPackSource.getPackDefinition();
        return new ResolvedPack(definition, definition.bothSidesMods(), List.of());
    }

    /** A pack with nothing of Vault Hunters' in it: another loader, no voice chat, no added mods. */
    private static ResolvedPack packOn(
            final ModLoader modLoader, final String modLoaderVersion,
            final String minecraftVersion, final int javaVersion) {
        return new ResolvedPack(
                new PackDefinition(
                        11, 22, ServerFiles.createFromFileId(33), "Another Pack", "1.0",
                        minecraftVersion, modLoader, modLoaderVersion, javaVersion,
                        List.of(), List.of(), MemoryGuidance.createDefault(), false),
                List.of(),
                List.of());
    }

    private static String generateFor(final ResolvedPack pack, final WorldType worldType) {
        final ServerSettings settings = new ServerSettings(
                Optional.empty(), Optional.empty(), worldType, 25565, 24454,
                "Another server", List.of(), List.of(), Optional.of("normal"), Optional.of(10));
        final OperationResult<String> yamlResult = new ComposeWriterService(true).generateComposeYaml(
                settings, pack, new MemoryAllocation(6, "chosen by you", MemorySource.SETTINGS), LINUX_PATHS, false);
        assertTrue(yamlResult.isSuccess());
        return yamlResult.getValue();
    }

    @Test
    void eachLoaderGetsItsOwnTypeVersionVariableAndJava() {
        final String neoForge = generateFor(
                packOn(ModLoader.NEOFORGE, "21.1.268", "1.21.1", 21), WorldType.NORMAL);
        assertTrue(neoForge.contains("    image: docker.io/itzg/minecraft-server:java21\n"), neoForge);
        assertTrue(neoForge.contains(
                "      TYPE: NEOFORGE\n      VERSION: \"1.21.1\"\n      NEOFORGE_VERSION: \"21.1.268\"\n"), neoForge);

        final String fabric = generateFor(packOn(ModLoader.FABRIC, "0.20.1", "1.21.1", 21), WorldType.NORMAL);
        assertTrue(fabric.contains("      TYPE: FABRIC\n"), fabric);
        assertTrue(fabric.contains("      FABRIC_LOADER_VERSION: \"0.20.1\"\n"), fabric);

        final String quilt = generateFor(packOn(ModLoader.QUILT, "0.29.2", "1.20.1", 17), WorldType.NORMAL);
        assertTrue(quilt.contains("      TYPE: QUILT\n"), quilt);
        assertTrue(quilt.contains("      QUILT_LOADER_VERSION: \"0.29.2\"\n"), quilt);

        final String oldForge = generateFor(packOn(ModLoader.FORGE, "36.2.42", "1.16.5", 8), WorldType.NORMAL);
        assertTrue(oldForge.contains("    image: docker.io/itzg/minecraft-server:java8\n"), oldForge);
        assertTrue(oldForge.contains("      FORGE_VERSION: \"36.2.42\"\n"), oldForge);
    }

    @Test
    void aPackWithoutVoiceChatOpensOnlyTheGamePort() {
        final String yaml = generateFor(packOn(ModLoader.FABRIC, "0.20.1", "1.21.1", 21), WorldType.NORMAL);

        assertTrue(yaml.contains("    ports:\n      - \"25565:25565/tcp\"\n\n"), yaml);
        assertFalse(yaml.contains("24454"), yaml);
    }

    @Test
    void aPackNobodyMeasuredGetsThreeGigabytesBeyondTheHeap() {
        final String yaml = generateFor(packOn(ModLoader.NEOFORGE, "21.1.268", "1.21.1", 21), WorldType.NORMAL);

        assertTrue(yaml.contains("      MEMORY: 6G\n"), yaml);
        assertTrue(yaml.contains("    mem_limit: 9g\n"), yaml);
    }

    @Test
    void largeBiomesIsNamedForTheMinecraftVersion() {
        assertTrue(generateFor(packOn(ModLoader.FORGE, "40.3.11", "1.18.2", 17), WorldType.LARGE_BIOMES)
                .contains("      LEVEL_TYPE: largeBiomes\n"));
        assertTrue(generateFor(packOn(ModLoader.NEOFORGE, "21.1.268", "1.21.1", 21), WorldType.LARGE_BIOMES)
                .contains("      LEVEL_TYPE: minecraft:large_biomes\n"));
    }

    @Test
    void theLinuxGoldenFileCarriesTheSelinuxLabels() {
        final OperationResult<String> yamlResult = new ComposeWriterService(true)
                .generateComposeYaml(
                        ServerSettings.defaultSettings(),
                        builtInPack(),
                        new MemoryAllocation(8, "suggested from 11.2 GB free", MemorySource.SUGGESTED),
                        LINUX_PATHS,
                        false);

        assertTrue(yamlResult.isSuccess());
        assertEquals("""
                # Generated by ServerCraft - edit in the app, not by hand.
                name: servercraft

                services:
                  # Owns the network and the published ports. The server and the tunnel agent
                  # join it, so either can restart without cutting the other off.
                  network:
                    image: docker.io/library/alpine:3
                    container_name: servercraft-network
                    command: ["sh", "-c", "trap 'exit 0' TERM; while true; do sleep 3600 & wait $$!; done"]
                    restart: unless-stopped
                    ports:
                      - "25565:25565/tcp"
                      - "24454:24454/udp"

                  minecraft:
                    image: docker.io/itzg/minecraft-server:java17
                    container_name: servercraft
                    network_mode: "service:network"
                    depends_on:
                      - network
                    environment:
                      EULA: "TRUE"
                      TYPE: FORGE
                      VERSION: "1.18.2"
                      FORGE_VERSION: "40.3.11"
                      # The pack team's official server-files zip. ServerCraft unpacks it into /data
                      # before the start; the image does it when ServerCraft can't write there.
                      GENERIC_PACK: /packs/server-files.zip
                      # Mods on top of the pack, by numeric project:file ID (slugs need search,
                      # which this API key cannot use).
                      CURSEFORGE_FILES: "274259:5141758,1023364:5766975"
                      CF_API_KEY: ${CF_API_KEY}
                      # 8 GB heap, suggested from 11.2 GB free.
                      MEMORY: 8G
                      USE_AIKAR_FLAGS: "TRUE"
                      ALLOW_FLIGHT: "TRUE"
                      LEVEL_TYPE: the_vault:sky_vaults
                      MOTD: "A Vault Hunters Third Edition Remastered server"
                      ONLINE_MODE: "TRUE"
                      ENABLE_WHITELIST: "TRUE"
                      ENFORCE_WHITELIST: "TRUE"
                      # RCON stays inside the container: the port is never published.
                      RCON_PASSWORD: ${RCON_PASSWORD}
                      DIFFICULTY: "normal"
                      VIEW_DISTANCE: "10"
                    mem_limit: 10g
                    stop_grace_period: 2m
                    restart: unless-stopped
                    volumes:
                      - /home/owner/.local/share/servercraft/data:/data:Z
                      - /home/owner/.cache/servercraft/downloads/10203038/server-files.zip:/packs/server-files.zip:ro,Z
                """, yamlResult.getValue());
    }

    @Test
    void theNonLinuxGoldenFileHasNoLabels() {
        final OperationResult<String> yamlResult = new ComposeWriterService(false)
                .generateComposeYaml(
                        ServerSettings.defaultSettings(),
                        builtInPack(),
                        new MemoryAllocation(8, "set in the settings", MemorySource.SETTINGS),
                        LINUX_PATHS,
                        true);

        assertTrue(yamlResult.isSuccess());
        final String yaml = yamlResult.getValue();
        assertFalse(yaml.contains(":Z"));
        assertFalse(yaml.contains(",Z"));
        assertTrue(yaml.contains("volumes:\n"
                + "      - /home/owner/.local/share/servercraft/data:/data\n"
                + "      - /home/owner/.cache/servercraft/downloads/10203038/server-files.zip:/packs/server-files.zip:ro\n"));
        assertTrue(yaml.contains(
                "      - /home/owner/.local/share/servercraft/playit-secret-key:/run/secrets/playit-secret-key:ro\n"));
    }

    @Test
    void theSettingsChooseTheWorldTypePortsMemoryAndMotd() {
        final ServerSettings customSettings = new ServerSettings(
                Optional.empty(), Optional.of(6), WorldType.NORMAL, 25599, 24499,
                "Our \"vault\" \\ nights", List.of(), List.of(), Optional.of("hard"), Optional.of(12));

        final OperationResult<String> yamlResult = new ComposeWriterService(false)
                .generateComposeYaml(
                        customSettings,
                        builtInPack(),
                        new MemoryAllocation(6, "set in the settings", MemorySource.SETTINGS),
                        LINUX_PATHS,
                        false);

        assertTrue(yamlResult.isSuccess());
        final String yaml = yamlResult.getValue();
        assertTrue(yaml.contains("LEVEL_TYPE: default\n"));
        assertTrue(yaml.contains("MEMORY: 6G\n"));
        assertTrue(yaml.contains("mem_limit: 8g\n"));
        assertTrue(yaml.contains("MOTD: \"Our \\\"vault\\\" \\\\ nights\"\n"));
        assertTrue(yaml.contains("- \"25599:25565/tcp\"\n"));
        assertTrue(yaml.contains("- \"24499:24454/udp\"\n"));
        assertTrue(yaml.contains("DIFFICULTY: \"hard\"\n"));
        assertTrue(yaml.contains("VIEW_DISTANCE: \"12\"\n"));
    }

    @Test
    void aStoredPlayitKeyAddsTheTunnelAgentOnTheSharedNetwork() {
        final OperationResult<String> yamlResult = new ComposeWriterService(true)
                .generateComposeYaml(
                        ServerSettings.defaultSettings(),
                        builtInPack(),
                        new MemoryAllocation(8, "chosen by you", MemorySource.SETTINGS),
                        LINUX_PATHS,
                        true);

        assertTrue(yamlResult.isSuccess());
        assertTrue(yamlResult.getValue().endsWith("""

                  # The playit.gg tunnel agent: friends outside this network join through it.
                  # It reaches the server at 127.0.0.1, the tunnels' default local address.
                  playit:
                    image: ghcr.io/playit-cloud/playit-agent:latest
                    container_name: servercraft-playit
                    network_mode: "service:network"
                    depends_on:
                      - network
                    environment:
                      # The key stays in its own owner-only file, never in the environment.
                      SECRET_KEY_FILE: /run/secrets/playit-secret-key
                    restart: unless-stopped
                    volumes:
                      - /home/owner/.local/share/servercraft/playit-secret-key:/run/secrets/playit-secret-key:ro,Z
                """), yamlResult.getValue());
    }

    @Test
    void withoutAPlayitKeyThereIsNoTunnelAgent() {
        final OperationResult<String> yamlResult = new ComposeWriterService(true)
                .generateComposeYaml(
                        ServerSettings.defaultSettings(),
                        builtInPack(),
                        new MemoryAllocation(8, "chosen by you", MemorySource.SETTINGS),
                        LINUX_PATHS,
                        false);

        assertTrue(yamlResult.isSuccess());
        assertFalse(yamlResult.getValue().contains("playit"));
        assertFalse(yamlResult.getValue().contains("SECRET_KEY"));
    }

    @Test
    void onlyTheNetworkHolderPublishesPorts() {
        final OperationResult<String> yamlResult = new ComposeWriterService(true)
                .generateComposeYaml(
                        ServerSettings.defaultSettings(),
                        builtInPack(),
                        new MemoryAllocation(8, "chosen by you", MemorySource.SETTINGS),
                        LINUX_PATHS,
                        true);

        assertTrue(yamlResult.isSuccess());
        final String yaml = yamlResult.getValue();
        assertEquals(1, yaml.split("\n    ports:\n", -1).length - 1, "one ports: block");
        assertTrue(yaml.indexOf("    ports:") < yaml.indexOf("  minecraft:"), "ports belong to the holder");
        assertEquals(2, yaml.split("network_mode: \"service:network\"", -1).length - 1,
                "the server and the agent both join the holder's network");
    }

    @Test
    void theWrittenFileMatchesTheGeneratedText(@TempDir final Path dataDirectory)
            throws IOException {
        final ComposeWriterService writer = new ComposeWriterService(true);
        final OperationResult<String> yamlResult = writer.generateComposeYaml(
                ServerSettings.defaultSettings(), builtInPack(),
                new MemoryAllocation(8, "suggested from 11.2 GB free", MemorySource.SUGGESTED), LINUX_PATHS, true);

        final OperationResult<Void> writeResult = writer.writeComposeFile(
                dataDirectory.resolve("compose.yaml"),
                ServerSettings.defaultSettings(), builtInPack(),
                new MemoryAllocation(8, "suggested from 11.2 GB free", MemorySource.SUGGESTED), LINUX_PATHS, true);

        assertTrue(writeResult.isSuccess());
        assertEquals(yamlResult.getValue(),
                Files.readString(dataDirectory.resolve("compose.yaml")));
    }

    @Test
    void whatThePackDecidesIsLeftOutSoItsServerPropertiesStay() {
        final ServerSettings settings = ServerSettings.defaultSettings()
                .createSettingsForNewServer(Optional.empty(), "Another server", WorldType.FROM_PACK)
                .withPackDefaults();

        final String yaml = new ComposeWriterService(true).generateComposeYaml(
                settings, packOn(ModLoader.NEOFORGE, "21.1.268", "1.21.1", 21),
                new MemoryAllocation(6, "chosen by you", MemorySource.SETTINGS), LINUX_PATHS, false).getValue();

        for (final String variable : List.of("LEVEL_TYPE", "DIFFICULTY", "VIEW_DISTANCE")) {
            assertFalse(yaml.contains(variable), yaml);
        }
    }
}
