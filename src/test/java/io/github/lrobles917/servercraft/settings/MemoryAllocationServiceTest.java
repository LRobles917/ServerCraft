package io.github.lrobles917.servercraft.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;

/**
 * {@link MemoryAllocationService}: #10's rules — the suggestion from
 * {@code /proc/meminfo}, the clamp boundaries, the fallback, and the priority order.
 */
class MemoryAllocationServiceTest {

    private static final long KIB_PER_GIB = 1024L * 1024L;

    @Test
    void parsesMemAvailableFromSampleMeminfo() {
        final String meminfoText = """
                MemTotal:       32719668 kB
                MemFree:         1234567 kB
                MemAvailable:   11739612 kB
                Buffers:          234567 kB
                """;

        assertEquals(OptionalLong.of(11_739_612L), MemoryAllocationService.parseMemAvailableKiB(meminfoText));
    }

    @Test
    void meminfoWithoutTheLineOrWithGarbageYieldsNothing() {
        assertEquals(OptionalLong.empty(),
                MemoryAllocationService.parseMemAvailableKiB("MemTotal: 100 kB\nMemFree: 50 kB\n"));
        assertEquals(OptionalLong.empty(), MemoryAllocationService.parseMemAvailableKiB("MemAvailable: soon kB"));
        assertEquals(OptionalLong.empty(), MemoryAllocationService.parseMemAvailableKiB(null));
    }

    @Test
    void suggestsFreeMemoryMinusHeadroomRoundedDown() {
        // 11.2 GiB available -> 11 - 3 = 8 GB.
        final MemoryAllocation suggestion =
                MemoryAllocationService.suggestFromMemAvailableKiB((long) (11.2 * KIB_PER_GIB));

        assertEquals(8, suggestion.gigabytes());
        assertTrue(suggestion.reason().startsWith("suggested from 11.2 GB free"));
    }

    @Test
    void clampsTheBoundaries() {
        // 40 GiB available -> 37, clamped down to 12.
        assertEquals(12, MemoryAllocationService.suggestFromMemAvailableKiB(40 * KIB_PER_GIB).gigabytes());
        // 6 GiB available -> 3, clamped up to 4.
        assertEquals(4, MemoryAllocationService.suggestFromMemAvailableKiB(6 * KIB_PER_GIB).gigabytes());
        // exactly at the clamp edges: 15 GiB -> 12; 7 GiB -> 4.
        assertEquals(12, MemoryAllocationService.suggestFromMemAvailableKiB(15 * KIB_PER_GIB).gigabytes());
        assertEquals(4, MemoryAllocationService.suggestFromMemAvailableKiB(7 * KIB_PER_GIB).gigabytes());
    }

    @Test
    void unreadableMeminfoFallsBackTo8GBWithAReason() {
        final OperationResult<MemoryAllocation> suggestionResult =
                new MemoryAllocationService(() -> null, OptionalLong::empty).suggestMemoryAllocation();

        assertTrue(suggestionResult.isSuccess());
        assertEquals(8, suggestionResult.getValue().gigabytes());
        assertTrue(suggestionResult.getValue().reason().contains("couldn't read free memory"));
        assertEquals(MemorySource.FALLBACK, suggestionResult.getValue().source());
    }

    @Test
    void thePriorityOrderIsFlagThenEnvironmentThenSettingsThenSuggestion() {
        final MemoryAllocationService service = new MemoryAllocationService(() -> "MemAvailable: 1 kB", OptionalLong::empty);

        final OperationResult<MemoryAllocation> flagResult = service.resolveMemoryAllocation(
                Optional.of(6), Map.of("SERVERCRAFT_MEMORY", "8"), OptionalInt.of(10));
        assertEquals(10, flagResult.getValue().gigabytes());
        assertEquals("set by --memory", flagResult.getValue().reason());

        final OperationResult<MemoryAllocation> environmentResult = service.resolveMemoryAllocation(
                Optional.of(6), Map.of("SERVERCRAFT_MEMORY", "8G"), OptionalInt.empty());
        assertEquals(8, environmentResult.getValue().gigabytes());
        assertEquals("set by SERVERCRAFT_MEMORY", environmentResult.getValue().reason());

        final OperationResult<MemoryAllocation> settingsResult = service.resolveMemoryAllocation(
                Optional.of(6), Map.of(), OptionalInt.empty());
        assertEquals(6, settingsResult.getValue().gigabytes());
        assertEquals("chosen by you", settingsResult.getValue().reason());
        assertEquals(MemorySource.SETTINGS, settingsResult.getValue().source());

        // 1 KiB available, clamped up to the 4 GB minimum.
        final OperationResult<MemoryAllocation> suggestionResult = service.resolveMemoryAllocation(
                Optional.empty(), Map.of(), OptionalInt.empty());
        assertEquals(4, suggestionResult.getValue().gigabytes());
        assertTrue(suggestionResult.getValue().reason().startsWith("suggested from"));
    }

    @Test
    void anUnparseableEnvironmentValueIsIgnoredNotTrusted() {
        final MemoryAllocationService service = new MemoryAllocationService(() -> "MemAvailable: 11739612 kB", OptionalLong::empty);

        assertEquals(6, service.resolveMemoryAllocation(
                Optional.of(6), Map.of("SERVERCRAFT_MEMORY", "lots"), OptionalInt.empty())
                .getValue().gigabytes());
    }

    @Test
    void parseGigabytesAcceptsPlainNumbersAndGSuffixed() {
        assertEquals(OptionalInt.of(8), MemoryAllocationService.parseGigabytes("8"));
        assertEquals(OptionalInt.of(8), MemoryAllocationService.parseGigabytes("8G"));
        assertEquals(OptionalInt.of(8), MemoryAllocationService.parseGigabytes(" 8g "));
        assertEquals(OptionalInt.empty(), MemoryAllocationService.parseGigabytes("G"));
        assertEquals(OptionalInt.empty(), MemoryAllocationService.parseGigabytes("0"));
        assertEquals(OptionalInt.empty(), MemoryAllocationService.parseGigabytes("64"));
        assertEquals(OptionalInt.empty(), MemoryAllocationService.parseGigabytes("eight"));
    }

    @Test
    void anAmountThatFitsAndIsComfortableRaisesNoConcern() {
        // 11.2 GB free: 8 GB + the container's 2 GB fits.
        final MemoryAllocationService service = new MemoryAllocationService(() -> "MemAvailable: 11739612 kB", OptionalLong::empty);

        assertEquals(List.of(), service.findMemoryConcerns(8));
    }

    @Test
    void anAmountLargerThanFreeRaisesAConcern() {
        final MemoryAllocationService service = new MemoryAllocationService(() -> "MemAvailable: 11739612 kB", OptionalLong::empty);

        final List<MemoryConcern> concerns = service.findMemoryConcerns(10);

        assertEquals(1, concerns.size());
        assertEquals("10 GB of RAM may not fit: only about 11 GB is free.", concerns.getFirst().message());
    }

    @Test
    void anAmountBelowSixGigabytesRaisesAConcern() {
        final List<MemoryConcern> concerns = new MemoryAllocationService(() -> "MemAvailable: 31000000 kB", OptionalLong::empty)
                .findMemoryConcerns(5);

        assertEquals(1, concerns.size());
        assertTrue(concerns.getFirst().message().contains("below 6 GB (5 GB chosen)"));
    }

    @Test
    void unreadableFreeMemoryRaisesNoFitConcern() {
        assertEquals(List.of(), new MemoryAllocationService(() -> null, OptionalLong::empty).findMemoryConcerns(12));
    }

    /** What Docker Desktop reports on a 16 GB Windows PC: half of it, minus the kernel's part. */
    private static final long SIXTEEN_GB_PC_ENGINE_BYTES = 8_254_390_272L;

    private static MemoryAllocationService serviceWithEngineMemory(final long engineMemoryBytes) {
        return new MemoryAllocationService(() -> null, () -> OptionalLong.of(engineMemoryBytes));
    }

    @Test
    void withoutMeminfoTheSuggestionFitsTheEngine() {
        final MemoryAllocation suggestion =
                serviceWithEngineMemory(SIXTEEN_GB_PC_ENGINE_BYTES).suggestMemoryAllocation().getValue();

        assertEquals(6, suggestion.gigabytes());
        assertEquals("suggested from the 7.7 GB Docker or Podman has", suggestion.reason());
        assertEquals(MemorySource.SUGGESTED, suggestion.source());
    }

    @Test
    void theEngineSuggestionIsClampedToo() {
        final long bytesPerGibibyte = 1024L * 1024L * 1024L;

        assertEquals(4, MemoryAllocationService.suggestFromEngineMemoryBytes(3 * bytesPerGibibyte).gigabytes());
        assertEquals(12, MemoryAllocationService.suggestFromEngineMemoryBytes(31 * bytesPerGibibyte).gigabytes());
    }

    @Test
    void anAmountTheEngineCannotHoldRaisesAConcernButTheSuggestedOneDoesNot() {
        final MemoryAllocationService service = serviceWithEngineMemory(SIXTEEN_GB_PC_ENGINE_BYTES);

        final List<MemoryConcern> concerns = service.findMemoryConcerns(8);

        assertEquals(1, concerns.size());
        assertEquals("8 GB of RAM may not fit: Docker or Podman only has 7.7 GB in total.",
                concerns.getFirst().message());
        assertEquals(List.of(), service.findMemoryConcerns(6));
    }

    @Test
    void theEngineIsNotAskedWhenMeminfoCanBeRead() {
        final MemoryAllocationService service = new MemoryAllocationService(
                () -> "MemAvailable: 11739612 kB",
                () -> {
                    throw new AssertionError("the engine must not be asked");
                });

        assertEquals(8, service.suggestMemoryAllocation().getValue().gigabytes());
        assertEquals(List.of(), service.findMemoryConcerns(8));
    }
}
