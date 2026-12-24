package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.MemorySource;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link StartPreparationService}: every Start rewrites compose.yaml with the heap the
 * #10 order picks at that moment, so the container runs with what the owner saw.
 */
class StartPreparationServiceTest {

    /** 11.2 GB free: the suggestion is 8 GB. */
    private static final String MEMINFO_11_GB_FREE = "MemAvailable:   11739612 kB\n";

    private static ServerSettings settingsWithMemory(final Optional<Integer> memoryGigabytes) {
        return new ServerSettings(
                Optional.empty(), memoryGigabytes, WorldType.SKY_VAULTS, 25565, 24454,
                "Our vault server", List.of("SneakyHelix"), List.of(), "normal", 10);
    }

    private static StartPreparationService preparationAt(
            final Path dataDirectory, final Path cacheDirectory, final Map<String, String> environment) {
        return new StartPreparationService(
                new HostPaths(dataDirectory, cacheDirectory, dataDirectory.resolve("data")),
                new ComposeWriterService(true),
                new MemoryAllocationService(() -> MEMINFO_11_GB_FREE, OptionalLong::empty),
                new PackResolutionService(new ModClassificationService()),
                environment);
    }

    @Test
    void autoMemoryIsSuggestedFromFreeRamAndWrittenToCompose(
            @TempDir final Path dataDirectory, @TempDir final Path cacheDirectory) throws IOException {
        final OperationResult<MemoryAllocation> prepareResult = preparationAt(dataDirectory, cacheDirectory, Map.of())
                .prepareComposeFile(settingsWithMemory(Optional.empty()), OptionalInt.empty());

        assertTrue(prepareResult.isSuccess(), () -> prepareResult.isFailure()
                ? prepareResult.getError().toString() : "unexpected failure");
        assertEquals(8, prepareResult.getValue().gigabytes());
        assertEquals(MemorySource.SUGGESTED, prepareResult.getValue().source());
        final String composeText = Files.readString(dataDirectory.resolve("compose.yaml"));
        assertTrue(composeText.contains("MEMORY: 8G"));
        assertTrue(composeText.contains("mem_limit: 10g"), composeText);
    }

    @Test
    void theTunnelAgentRunsExactlyWhenAPlayitKeyIsStored(
            @TempDir final Path dataDirectory, @TempDir final Path cacheDirectory) throws IOException {
        final StartPreparationService preparation = preparationAt(dataDirectory, cacheDirectory, Map.of());
        assertTrue(preparation.prepareComposeFile(settingsWithMemory(Optional.of(8)), OptionalInt.empty()).isSuccess());
        assertFalse(Files.readString(dataDirectory.resolve("compose.yaml")).contains("playit"));

        Files.writeString(dataDirectory.resolve("playit-secret-key"), "0123456789abcdef".repeat(4));
        assertTrue(preparation.prepareComposeFile(settingsWithMemory(Optional.of(8)), OptionalInt.empty()).isSuccess());

        assertTrue(Files.readString(dataDirectory.resolve("compose.yaml")).contains("  playit:\n"));
    }

    @Test
    void theFlagWinsOverEverything(@TempDir final Path dataDirectory, @TempDir final Path cacheDirectory)
            throws IOException {
        final OperationResult<MemoryAllocation> prepareResult =
                preparationAt(dataDirectory, cacheDirectory, Map.of("SERVERCRAFT_MEMORY", "7G"))
                        .prepareComposeFile(settingsWithMemory(Optional.of(6)), OptionalInt.of(9));

        assertTrue(prepareResult.isSuccess());
        assertEquals(new MemoryAllocation(9, "set by --memory", MemorySource.COMMAND_LINE), prepareResult.getValue());
        assertTrue(Files.readString(dataDirectory.resolve("compose.yaml")).contains("MEMORY: 9G"));
    }

    @Test
    void aChosenAmountIsUsedWhenNothingOverridesIt(
            @TempDir final Path dataDirectory, @TempDir final Path cacheDirectory) throws IOException {
        final OperationResult<MemoryAllocation> prepareResult = preparationAt(dataDirectory, cacheDirectory, Map.of())
                .prepareComposeFile(settingsWithMemory(Optional.of(10)), OptionalInt.empty());

        assertTrue(prepareResult.isSuccess());
        assertEquals(MemorySource.SETTINGS, prepareResult.getValue().source());
        assertTrue(Files.readString(dataDirectory.resolve("compose.yaml")).contains("MEMORY: 10G"));
    }
}
