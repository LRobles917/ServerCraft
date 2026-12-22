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

/**
 * The RAM rules from #10: suggest the heap from free memory, and resolve the effective
 * amount by priority — the {@code --memory <n>G} flag, then the {@code SERVERCRAFT_MEMORY}
 * environment variable, then {@code server.json}'s memory unless it is "auto", then the
 * suggestion, then 8 GB.
 *
 * <p>The suggestion reads {@code MemAvailable} from {@code /proc/meminfo} (not
 * {@code MemFree}: Linux counts reclaimable cache as available), subtracts 3 GB of
 * headroom for the desktop and the JVM's own ~1.1 GiB beyond the heap (measured in #1),
 * rounds down, and clamps to 4–12 GB. Where free memory can't be read — anything but
 * Linux — it falls back to 8 GB and says so.
 */
public final class MemoryAllocationService implements Service {

    /**
     * Headroom subtracted from free memory before suggesting a heap.
     */
    static final int HEADROOM_GIGABYTES = 3;

    /**
     * The smallest heap worth giving Vault Hunters.
     */
    static final int MINIMUM_GIGABYTES = 4;

    /**
     * Above this a bigger heap mostly means longer GC pauses for a server this size.
     */
    static final int MAXIMUM_GIGABYTES = 12;

    /**
     * The fallback when free memory cannot be read.
     */
    static final int FALLBACK_GIGABYTES = 8;

    /**
     * The largest amount a flag or setting may name; anything above is refused as a typo.
     */
    public static final int LARGEST_ALLOWED_GIGABYTES = 32;

    /**
     * Below this Vault Hunters is likely to lag or crash; Start warns.
     */
    public static final int COMFORTABLE_MINIMUM_GIGABYTES = 6;

    /**
     * The container's memory cap is the heap plus this much (the JVM's own use beyond
     * the heap), so an amount "fits" when heap + this is free.
     */
    public static final int CONTAINER_OVERHEAD_GIGABYTES = 2;

    private static final Pattern MEM_AVAILABLE_LINE =
            Pattern.compile("MemAvailable:\\s+(\\d+)\\s+kB");

    private final Supplier<String> meminfoTextSupplier;

    /**
     * Reads the real {@code /proc/meminfo}.
     */
    public MemoryAllocationService() {
        this(MemoryAllocationService::readProcMeminfo);
    }

    /**
     * @param meminfoTextSupplier supplies the text of {@code /proc/meminfo}, or null
     *                            when it cannot be read; injected for tests
     */
    public MemoryAllocationService(final Supplier<String> meminfoTextSupplier) {
        this.meminfoTextSupplier = Objects.requireNonNull(meminfoTextSupplier, "meminfoTextSupplier");
    }

    /**
     * @return the suggested heap with its reason; 8 GB when free memory is unreadable
     */
    public OperationResult<MemoryAllocation> suggestMemoryAllocation() {
        final String meminfoText = meminfoTextSupplier.get();
        final OptionalLong memAvailableKiB = parseMemAvailableKiB(meminfoText);
        if (memAvailableKiB.isEmpty()) {
            return OperationResult.success(new MemoryAllocation(
                    FALLBACK_GIGABYTES,
                    "couldn't read free memory, so the default of " + FALLBACK_GIGABYTES + " GB is used",
                    MemorySource.FALLBACK));
        }
        return OperationResult.success(suggestFromMemAvailableKiB(memAvailableKiB.getAsLong()));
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
     * @return the heap the server will run with, and where it came from
     */
    public OperationResult<MemoryAllocation> resolveMemoryAllocation(
            final Optional<Integer> settingsMemoryGigabytes,
            final Map<String, String> environment,
            final OptionalInt commandLineGigabytes) {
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
        return suggestMemoryAllocation();
    }

    /**
     * Checks a heap size against this machine right now: does heap + the container's
     * overhead fit in the free RAM, and is it at least the comfortable minimum? Both the
     * window (live, under the RAM control) and Start's preflight use this.
     *
     * @param gigabytes the heap size to check
     * @return the concerns, empty when the amount is fine; free RAM that can't be read
     *         raises no "may not fit" concern
     */
    public List<MemoryConcern> findMemoryConcerns(final int gigabytes) {
        final List<MemoryConcern> concerns = new ArrayList<>();
        final OptionalLong memAvailableKiB = getMemAvailableKiB();
        if (memAvailableKiB.isPresent()) {
            final long freeGigabytes = memAvailableKiB.getAsLong() / (1024L * 1024L);
            if (gigabytes + CONTAINER_OVERHEAD_GIGABYTES > freeGigabytes) {
                concerns.add(new MemoryConcern(
                        gigabytes + " GB of RAM may not fit: only about " + freeGigabytes + " GB is free.",
                        "Close the game client, lower the memory in the server screen, or continue anyway."));
            }
        }
        if (gigabytes < COMFORTABLE_MINIMUM_GIGABYTES) {
            concerns.add(new MemoryConcern(
                    "Vault Hunters is likely to lag or crash below " + COMFORTABLE_MINIMUM_GIGABYTES
                            + " GB (" + gigabytes + " GB chosen).",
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
     * @return the clamped suggestion and its reason
     */
    static MemoryAllocation suggestFromMemAvailableKiB(final long memAvailableKiB) {
        final double availableGigabytes = memAvailableKiB * 1024.0 / (1024L * 1024L * 1024L);
        final int suggested = Math.clamp(
                (int) Math.floor(availableGigabytes) - HEADROOM_GIGABYTES,
                MINIMUM_GIGABYTES,
                MAXIMUM_GIGABYTES);
        return new MemoryAllocation(
                suggested,
                "suggested from %.1f GB free".formatted(availableGigabytes),
                MemorySource.SUGGESTED);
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
