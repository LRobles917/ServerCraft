package io.github.lrobles917.servercraft.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.runtime.ContainerEngineMemoryService;
import io.github.lrobles917.servercraft.runtime.ContainerRuntimeService;

/**
 * The RAM rules from #10: suggest the heap from free memory, and resolve the effective
 * amount by priority — the {@code --memory <n>G} flag, then the {@code SERVERCRAFT_MEMORY}
 * environment variable, then the server's own saved memory unless it is "auto", then the
 * suggestion, then 8 GB.
 *
 * <p>The suggestion reads {@code MemAvailable} from {@code /proc/meminfo} (not
 * {@code MemFree}: Linux counts reclaimable cache as available), subtracts the room the
 * container needs beyond the heap and 1 GB for the desktop, rounds down, and keeps within
 * the pack's own range. Each pack says how much it wants ({@link MemoryGuidance}, #40):
 * Vault Hunters gets 4 to 12 GB and a warning below 6 GB.
 *
 * <p>Windows and macOS have no {@code /proc/meminfo}. There the container engine runs in
 * a virtual machine with its own share of the PC's memory, so the suggestion and the "may
 * not fit" warning use that share instead (#31). When the engine doesn't answer either,
 * it falls back to 8 GB and says so.
 */
public final class MemoryAllocationService implements Service {

    /**
     * Free memory left for the desktop when suggesting a heap, besides what the container
     * needs beyond the heap.
     */
    static final int DESKTOP_HEADROOM_GIGABYTES = 1;

    /**
     * The fallback when free memory cannot be read, kept within the pack's range.
     */
    static final int FALLBACK_GIGABYTES = 8;

    /**
     * The largest amount a flag or setting may name; anything above is refused as a typo.
     */
    public static final int LARGEST_ALLOWED_GIGABYTES = 32;

    /**
     * The engine's virtual machine has no desktop to share with, so it needs this much less
     * than the container's memory cap. A 16 GB PC gives Docker Desktop about 7.7 GB, which
     * fits a 6 GB heap for a pack that needs 2 GB beyond it.
     */
    static final double ENGINE_OVERHEAD_REDUCTION_GIGABYTES = 0.5;

    private static final double BYTES_PER_GIGABYTE = 1024.0 * 1024.0 * 1024.0;

    private static final Pattern MEM_AVAILABLE_LINE =
            Pattern.compile("MemAvailable:\\s+(\\d+)\\s+kB");

    private final Supplier<String> meminfoTextSupplier;
    private final Supplier<OptionalLong> engineMemoryBytesSupplier;

    /**
     * @param meminfoTextSupplier       supplies the text of {@code /proc/meminfo}, or null
     *                                  when it cannot be read
     * @param engineMemoryBytesSupplier supplies the container engine's total memory, or
     *                                  empty when it doesn't answer; only asked when there
     *                                  is no {@code /proc/meminfo}
     */
    public MemoryAllocationService(
            final Supplier<String> meminfoTextSupplier,
            final Supplier<OptionalLong> engineMemoryBytesSupplier) {
        this.meminfoTextSupplier = Objects.requireNonNull(meminfoTextSupplier, "meminfoTextSupplier");
        this.engineMemoryBytesSupplier =
                Objects.requireNonNull(engineMemoryBytesSupplier, "engineMemoryBytesSupplier");
    }

    /**
     * @param commandRunner asks the container engine for its memory where
     *                      {@code /proc/meminfo} doesn't exist
     * @return the rules for the computer ServerCraft runs on
     */
    public static MemoryAllocationService createForThisComputer(final CommandRunner commandRunner) {
        return new MemoryAllocationService(
                MemoryAllocationService::readProcMeminfo,
                new ContainerEngineMemoryService(commandRunner, new ContainerRuntimeService(commandRunner))
                        ::readTotalMemoryBytes);
    }

    /**
     * @param guidance how much RAM the pack wants
     * @return the suggested heap with its reason; 8 GB, or the nearest amount in the pack's
     *         range, when free memory is unreadable
     */
    public OperationResult<MemoryAllocation> suggestMemoryAllocation(final MemoryGuidance guidance) {
        Objects.requireNonNull(guidance, "guidance");
        final String meminfoText = meminfoTextSupplier.get();
        final OptionalLong memAvailableKiB = parseMemAvailableKiB(meminfoText);
        if (memAvailableKiB.isEmpty()) {
            final OptionalLong engineMemoryBytes = engineMemoryBytesSupplier.get();
            if (engineMemoryBytes.isPresent()) {
                return OperationResult.success(suggestFromEngineMemoryBytes(engineMemoryBytes.getAsLong(), guidance));
            }
            final int fallbackGigabytes = clampToRange(FALLBACK_GIGABYTES, guidance);
            return OperationResult.success(new MemoryAllocation(
                    fallbackGigabytes,
                    "couldn't read free memory, so the default of " + fallbackGigabytes + " GB is used",
                    MemorySource.FALLBACK));
        }
        return OperationResult.success(suggestFromMemAvailableKiB(memAvailableKiB.getAsLong(), guidance));
    }

    /**
     * Resolves the effective heap by priority: the command-line flag, the
     * {@code SERVERCRAFT_MEMORY} environment variable, the settings file's memory
     * (unless it is "auto"), then the suggestion. An unparseable environment value or
     * flag is ignored rather than trusted.
     *
     * @param settingsMemoryGigabytes the settings file's memory, empty for "auto"
     * @param environment             the process environment
     * @param commandLineGigabytes    the {@code --memory} flag, when given
     * @param guidance                how much RAM the pack wants
     * @return the heap the server will run with, and where it came from
     */
    public OperationResult<MemoryAllocation> resolveMemoryAllocation(
            final Optional<Integer> settingsMemoryGigabytes,
            final Map<String, String> environment,
            final OptionalInt commandLineGigabytes,
            final MemoryGuidance guidance) {
        Objects.requireNonNull(settingsMemoryGigabytes, "settingsMemoryGigabytes");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(commandLineGigabytes, "commandLineGigabytes");
        if (commandLineGigabytes.isPresent()) {
            return OperationResult.success(new MemoryAllocation(
                    commandLineGigabytes.getAsInt(), "set by --memory", MemorySource.COMMAND_LINE));
        }
        final String environmentValue = environment.getOrDefault("SERVERCRAFT_MEMORY", "");
        if (!environmentValue.isBlank()) {
            final OptionalInt parsedEnvironmentGigabytes = parseGigabytes(environmentValue);
            if (parsedEnvironmentGigabytes.isPresent()) {
                return OperationResult.success(new MemoryAllocation(
                        parsedEnvironmentGigabytes.getAsInt(), "set by SERVERCRAFT_MEMORY",
                        MemorySource.ENVIRONMENT));
            }
        }
        if (settingsMemoryGigabytes.isPresent()) {
            return OperationResult.success(new MemoryAllocation(
                    settingsMemoryGigabytes.get(), "chosen by you", MemorySource.SETTINGS));
        }
        return suggestMemoryAllocation(guidance);
    }

    /**
     * Checks a heap size against this machine right now: does heap + the container's
     * overhead fit in the free RAM, and is it enough for the pack? Both the
     * window (live, under the RAM control) and Start's preflight use this.
     *
     * @param gigabytes the heap size to check
     * @param guidance  how much RAM the pack wants
     * @return the concerns, empty when the amount is fine; memory that can't be read
     *         raises no "may not fit" concern
     */
    public List<MemoryConcern> findMemoryConcerns(final int gigabytes, final MemoryGuidance guidance) {
        Objects.requireNonNull(guidance, "guidance");
        final List<MemoryConcern> concerns = new ArrayList<>();
        final OptionalLong memAvailableKiB = getMemAvailableKiB();
        if (memAvailableKiB.isPresent()) {
            final long freeGigabytes = memAvailableKiB.getAsLong() / (1024L * 1024L);
            if (gigabytes + guidance.containerOverheadGigabytes() > freeGigabytes) {
                concerns.add(new MemoryConcern(
                        gigabytes + " GB of RAM may not fit: only about " + freeGigabytes + " GB is free.",
                        "Close the game client, lower the memory in the server screen, or continue anyway."));
            }
        } else {
            final OptionalLong engineMemoryBytes = engineMemoryBytesSupplier.get();
            if (engineMemoryBytes.isPresent()
                    && gigabytes > getLargestHeapThatFitsEngine(engineMemoryBytes.getAsLong(), guidance)) {
                concerns.add(new MemoryConcern(
                        "%d GB of RAM may not fit: Docker or Podman only has %.1f GB in total.".formatted(
                                gigabytes, engineMemoryBytes.getAsLong() / BYTES_PER_GIGABYTE),
                        "Lower the memory in the server screen, or give Docker more"
                                + " (the hosting guide says how)."));
            }
        }
        if (gigabytes < guidance.warnBelowGigabytes()) {
            concerns.add(new MemoryConcern(
                    guidance.lowMemoryWarning() + " (" + gigabytes + " GB chosen).",
                    "Raise the memory in the server screen if this PC has room."));
        }
        return List.copyOf(concerns);
    }

    /**
     * @return the free memory this machine reports right now, in KiB, or empty when it
     *         cannot be read (anything but Linux); preflight uses it to warn, not block
     */
    public OptionalLong getMemAvailableKiB() {
        return parseMemAvailableKiB(meminfoTextSupplier.get());
    }

    /**
     * @param meminfoText the text of {@code /proc/meminfo}, or null when unreadable
     * @return the {@code MemAvailable} value in KiB, or empty when it is not there or
     *         not a number
     */
    static OptionalLong parseMemAvailableKiB(final String meminfoText) {
        if (meminfoText == null) {
            return OptionalLong.empty();
        }
        final Matcher availableMatcher = MEM_AVAILABLE_LINE.matcher(meminfoText);
        if (!availableMatcher.find()) {
            return OptionalLong.empty();
        }
        try {
            return OptionalLong.of(Long.parseLong(availableMatcher.group(1)));
        } catch (final NumberFormatException unparsableValue) {
            return OptionalLong.empty();
        }
    }

    /**
     * @param memAvailableKiB the free memory in KiB
     * @param guidance        how much RAM the pack wants
     * @return the suggestion, within the pack's range, and its reason
     */
    static MemoryAllocation suggestFromMemAvailableKiB(final long memAvailableKiB, final MemoryGuidance guidance) {
        final double availableGigabytes = memAvailableKiB * 1024.0 / (1024L * 1024L * 1024L);
        final int suggested = clampToRange(
                (int) Math.floor(availableGigabytes)
                        - guidance.containerOverheadGigabytes() - DESKTOP_HEADROOM_GIGABYTES,
                guidance);
        return new MemoryAllocation(
                suggested,
                "suggested from %.1f GB free".formatted(availableGigabytes),
                MemorySource.SUGGESTED);
    }

    /**
     * @param engineMemoryBytes the container engine's total memory
     * @param guidance          how much RAM the pack wants
     * @return the suggestion, within the pack's range, and its reason
     */
    static MemoryAllocation suggestFromEngineMemoryBytes(
            final long engineMemoryBytes, final MemoryGuidance guidance) {
        return new MemoryAllocation(
                clampToRange(getLargestHeapThatFitsEngine(engineMemoryBytes, guidance), guidance),
                "suggested from the %.1f GB Docker or Podman has".formatted(
                        engineMemoryBytes / BYTES_PER_GIGABYTE),
                MemorySource.SUGGESTED);
    }

    private static int getLargestHeapThatFitsEngine(final long engineMemoryBytes, final MemoryGuidance guidance) {
        return (int) Math.floor(engineMemoryBytes / BYTES_PER_GIGABYTE
                - guidance.containerOverheadGigabytes() + ENGINE_OVERHEAD_REDUCTION_GIGABYTES);
    }

    private static int clampToRange(final int gigabytes, final MemoryGuidance guidance) {
        return Math.clamp(gigabytes, guidance.smallestSuggestionGigabytes(), guidance.largestSuggestionGigabytes());
    }

    /**
     * @param value a memory amount like "8", "8G" or "8g"
     * @return the gigabytes, or empty when the text names no sane amount
     */
    public static OptionalInt parseGigabytes(final String value) {
        final String trimmedValue = value.trim();
        final String digitsOnly = trimmedValue.endsWith("G") || trimmedValue.endsWith("g")
                ? trimmedValue.substring(0, trimmedValue.length() - 1)
                : trimmedValue;
        if (digitsOnly.isEmpty()) {
            return OptionalInt.empty();
        }
        try {
            final int gigabytes = Integer.parseInt(digitsOnly);
            return gigabytes >= 1 && gigabytes <= LARGEST_ALLOWED_GIGABYTES
                    ? OptionalInt.of(gigabytes)
                    : OptionalInt.empty();
        } catch (final NumberFormatException unparsableValue) {
            return OptionalInt.empty();
        }
    }

    private static String readProcMeminfo() {
        try {
            return Files.readString(Path.of("/proc/meminfo"));
        } catch (final IOException | SecurityException unreadableFile) {
            return null;
        }
    }
}
