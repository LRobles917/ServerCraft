package io.github.lrobles917.servercraft.update;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A ServerCraft version such as 1.10.0, compared number by number: 1.10.0 is newer than
 * 1.9.0.
 *
 * @param numbers the version's numbers, most significant first
 */
public record AppVersion(List<Integer> numbers) {

    private static final Pattern VERSION_TEXT = Pattern.compile("v?(\\d{1,6}(?:\\.\\d{1,6}){1,3})");

    public AppVersion {
        numbers = List.copyOf(numbers);
    }

    /**
     * @param versionText a version or a release tag, e.g. {@code 1.10.0} or {@code v1.10.0}
     * @return the version, or empty when the text is anything else, such as 1.2.0-beta
     */
    public static Optional<AppVersion> parse(final String versionText) {
        final var versionMatcher = VERSION_TEXT.matcher(Objects.requireNonNull(versionText, "versionText").trim());
        if (!versionMatcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new AppVersion(
                Arrays.stream(versionMatcher.group(1).split("\\.")).map(Integer::valueOf).toList()));
    }

    /**
     * @param otherVersion the version to compare with
     * @return true when this version came later; a missing number counts as 0
     */
    public boolean isNewerThan(final AppVersion otherVersion) {
        final int numberCount = Math.max(numbers.size(), otherVersion.numbers.size());
        for (int index = 0; index < numberCount; index++) {
            final int comparison = Integer.compare(getNumber(index), otherVersion.getNumber(index));
            if (comparison != 0) {
                return comparison > 0;
            }
        }
        return false;
    }

    private int getNumber(final int index) {
        return index < numbers.size() ? numbers.get(index) : 0;
    }

    /**
     * @return the version as people write it, e.g. {@code 1.10.0}
     */
    @Override
    public String toString() {
        return numbers.stream().map(String::valueOf).collect(Collectors.joining("."));
    }
}
