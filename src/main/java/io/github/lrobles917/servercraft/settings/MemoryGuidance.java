package io.github.lrobles917.servercraft.settings;

import java.util.Objects;

/**
 * How much RAM one pack wants: the range ServerCraft suggests from, when to warn that an
 * amount is low, and how much room the container needs beyond the heap.
 *
 * @param smallestSuggestionGigabytes the smallest heap ServerCraft suggests by itself
 * @param largestSuggestionGigabytes  the largest heap ServerCraft suggests by itself
 * @param warnBelowGigabytes          a heap smaller than this gets the warning; 0 for never
 * @param lowMemoryWarning            the warning, without the full stop, e.g. "Vault Hunters
 *                                    is likely to lag or crash below 6 GB"; blank for none
 * @param containerOverheadGigabytes  the container's memory cap is the heap plus this much,
 *                                    for what Java uses besides the heap
 */
public record MemoryGuidance(
        int smallestSuggestionGigabytes,
        int largestSuggestionGigabytes,
        int warnBelowGigabytes,
        String lowMemoryWarning,
        int containerOverheadGigabytes) {

    /**
     * The smallest heap worth suggesting for a modded server, unless the author asks for less.
     */
    static final int DEFAULT_SMALLEST_SUGGESTION_GIGABYTES = 4;

    /**
     * The largest suggestion when the author recommends nothing. Above this a bigger heap
     * mostly means longer garbage collection pauses for a server this size.
     */
    static final int DEFAULT_LARGEST_SUGGESTION_GIGABYTES = 12;

    /**
     * Room beyond the heap for a pack nobody has measured. A pack with 443 mods used
     * 1.9 GiB beyond its heap before anyone joined (#38), so 2 GB would be too tight.
     */
    static final int DEFAULT_CONTAINER_OVERHEAD_GIGABYTES = 3;

    private static final int MEGABYTES_PER_GIGABYTE = 1024;

    public MemoryGuidance {
        Objects.requireNonNull(lowMemoryWarning, "lowMemoryWarning");
        if (smallestSuggestionGigabytes < 1 || largestSuggestionGigabytes < smallestSuggestionGigabytes) {
            throw new IllegalArgumentException("the suggestion range is not valid: "
                    + smallestSuggestionGigabytes + " to " + largestSuggestionGigabytes + " GB");
        }
    }

    /**
     * @return the guidance for a pack whose author recommends no amount: the usual range
     *         and no low-memory warning, since nobody knows where it starts
     */
    public static MemoryGuidance createDefault() {
        return new MemoryGuidance(
                DEFAULT_SMALLEST_SUGGESTION_GIGABYTES,
                DEFAULT_LARGEST_SUGGESTION_GIGABYTES,
                0,
                "",
                DEFAULT_CONTAINER_OVERHEAD_GIGABYTES);
    }

    /**
     * @param packName             the pack's name, for the warning
     * @param recommendedMegabytes the RAM the pack's author recommends, as in a CurseForge
     *                             manifest's {@code recommendedRam}
     * @return guidance that suggests up to that amount and warns below it
     */
    public static MemoryGuidance createFromRecommendation(final String packName, final int recommendedMegabytes) {
        Objects.requireNonNull(packName, "packName");
        final int recommendedGigabytes = Math.clamp(
                Math.ceilDiv(recommendedMegabytes, MEGABYTES_PER_GIGABYTE),
                1,
                MemoryAllocationService.LARGEST_ALLOWED_GIGABYTES);
        return new MemoryGuidance(
                Math.min(DEFAULT_SMALLEST_SUGGESTION_GIGABYTES, recommendedGigabytes),
                recommendedGigabytes,
                recommendedGigabytes,
                "The author of " + packName + " recommends " + recommendedGigabytes + " GB",
                DEFAULT_CONTAINER_OVERHEAD_GIGABYTES);
    }
}
