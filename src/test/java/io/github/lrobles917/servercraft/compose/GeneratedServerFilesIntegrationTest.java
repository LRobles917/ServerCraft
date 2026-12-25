package io.github.lrobles917.servercraft.compose;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.download.CurseForgeFileService;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.runtime.ProcessCommandRunner;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import org.junit.jupiter.api.Test;

/**
 * Generates the real server files into {@code build/servercraft-generated/} — the same
 * files the app will write into the data directory — so the done-when check of #4 can
 * boot them with {@code podman compose} exactly as written. On this machine it uses the
 * real instance and the real cached server-files zip; the API key, when the repo's
 * {@code .env} exists, is read but never printed.
 */
class GeneratedServerFilesIntegrationTest {

    private static final Path DEFAULT_INSTANCE = Path.of(System.getProperty("user.home"),
            "Games/Minecraft_Mods/Instances/Vault Hunters Third Edition - Remastered");

    @Test
    void generatesTheServersFilesForTheLiveBootCheck() throws IOException {
        final Path generationDirectory = Path.of("build", "servercraft-generated").toAbsolutePath();
        final Optional<Path> instanceDirectory = Files.isRegularFile(
                DEFAULT_INSTANCE.resolve("minecraftinstance.json"))
                        ? Optional.of(DEFAULT_INSTANCE)
                        : Optional.empty();

        final OperationResult<ResolvedPack> packResult =
                new PackResolutionService(new ModClassificationService()).resolvePack(instanceDirectory);
        assertTrue(packResult.isSuccess(), () -> packResult.isFailure()
                ? packResult.getError().toString() : "unexpected failure");
        final ResolvedPack pack = packResult.getValue();

        final MemoryAllocation memory =
                MemoryAllocationService.createForThisComputer(new ProcessCommandRunner()).suggestMemoryAllocation(pack.definition().memoryGuidance()).getValue();
        final HostPaths hostPaths = new HostPaths(
                generationDirectory, AppPathsService.forCurrentSystem().getCacheDirectory(),
                generationDirectory.resolve("data"));
        final boolean linuxHost = System.getProperty("os.name", "")
                .toLowerCase(Locale.ROOT).contains("linux");
        final OperationResult<Void> composeWriteResult = new ComposeWriterService(linuxHost)
                .writeComposeFile(
                        generationDirectory.resolve("compose.yaml"),
                        ServerSettings.defaultSettings(),
                        pack,
                        memory,
                        hostPaths,
                        false);
        assertTrue(composeWriteResult.isSuccess(), () -> composeWriteResult.isFailure()
                ? composeWriteResult.getError().toString() : "unexpected failure");
        Files.createDirectories(generationDirectory.resolve("data"));

        final String composeYaml = Files.readString(generationDirectory.resolve("compose.yaml"));
        assertTrue(composeYaml.contains("LEVEL_TYPE: the_vault:sky_vaults"));
        assertTrue(composeYaml.contains("CURSEFORGE_FILES: \"274259:5141758,1023364:5766975\""));
        assertTrue(composeYaml.contains("GENERIC_PACK: /packs/server-files.zip"));
        assertTrue(composeYaml.contains("ONLINE_MODE: \"TRUE\""));
        assertTrue(composeYaml.contains("ENFORCE_WHITELIST: \"TRUE\""));
        assertTrue(composeYaml.contains("RCON_PASSWORD: ${RCON_PASSWORD}"));
        assertTrue(composeYaml.contains("MEMORY: " + memory.gigabytes() + "G"));

        writeTheEnvFileForTheLiveBoot(generationDirectory);

        // When the spike's cached zip is already on this machine, verify it against the
        // pack's SHA-1 — the same check the app runs before every start.
        final Path cachedZip = hostPaths.serverCacheDirectory()
                .resolve("downloads").resolve(String.valueOf(pack.definition().serverFiles().fileId()))
                .resolve("server-files.zip");
        if (Files.isRegularFile(cachedZip)) {
            final OperationResult<Path> zipResult = new CurseForgeFileService("unused-for-a-cached-file")
                    .ensureServerFilesZip(pack.definition(), hostPaths.serverCacheDirectory());
            assertTrue(zipResult.isSuccess(), () -> zipResult.isFailure()
                    ? zipResult.getError().toString() : "unexpected failure");
        }
    }

    private static void writeTheEnvFileForTheLiveBoot(final Path generationDirectory)
            throws IOException {
        final Path targetEnvFile = generationDirectory.resolve(".env");
        final Path repositoryEnvFile = Path.of(".env");
        if (!Files.exists(repositoryEnvFile) && !Files.exists(targetEnvFile)) {
            return; // A fresh checkout, such as on GitHub, has no key to boot with.
        }
        if (Files.isRegularFile(repositoryEnvFile) && !Files.exists(targetEnvFile)) {
            final String apiKey = readCurseForgeApiKey(repositoryEnvFile);
            if (!apiKey.isBlank()) {
                final EnvFileService envService = new EnvFileService();
                final OperationResult<Void> envWriteResult = envService.writeEnvFile(
                        targetEnvFile, apiKey, envService.generateRconPassword());
                assertTrue(envWriteResult.isSuccess(), () -> envWriteResult.isFailure()
                        ? envWriteResult.getError().toString() : "unexpected failure");
            }
        }
        assertTrue(Files.isRegularFile(targetEnvFile),
                "the .env for the live boot was not created");
        assertTrue(Files.readString(targetEnvFile).contains("CF_API_KEY='"));
    }

    private static String readCurseForgeApiKey(final Path envFile) throws IOException {
        for (final String line : Files.readAllLines(envFile)) {
            if (line.startsWith("CF_API_KEY='") && line.endsWith("'") && line.length() > 12) {
                return line.substring("CF_API_KEY='".length(), line.length() - 1);
            }
        }
        return "";
    }
}
