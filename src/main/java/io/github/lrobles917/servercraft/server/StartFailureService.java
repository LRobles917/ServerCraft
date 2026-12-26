package io.github.lrobles917.servercraft.server;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.instance.ModJarReader;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.serverfiles.ServerFilesBuildService;

/**
 * Reads the log of a start that failed and names the mod behind it (#43): one that only
 * works in the game, or a library that was left out. The texts are those of Forge, NeoForge
 * and Fabric, taken from real failed starts.
 */
public final class StartFailureService implements Service {

    /** Printed by the image when the game server ended, however it ended. */
    private static final Pattern SERVER_ENDED_LINE =
            Pattern.compile("mc-server-runner\\s+(Done|Minecraft server failed)");

    /** The first line of every start, so an earlier one in the same log doesn't count. */
    private static final String START_LINE = "[init] Running as uid";

    private static final Pattern COLOUR_CODES = Pattern.compile("\u001B\\[[0-9;]*m|\u00A7.");

    private static final List<Pattern> MISSING_MOD_LINES = List.of(
            Pattern.compile("Mod ID: '(?<missing>[^']+)', Requested by: '(?<needing>[^']+)'.*\\[MISSING]"),
            Pattern.compile("Mod '[^']*' \\((?<needing>[^)]+)\\).* requires .* of (?:mod )?(?:'[^']*' \\()?"
                    + "(?<missing>[\\w-]+)\\)?, which is missing"));

    /** Lines where the loader itself names the mod that failed. */
    private static final List<Pattern> NAMED_MOD_LINES = List.of(
            Pattern.compile("Mod File: .*?(?<mod>[^/\\\\]+\\.jar)"),
            Pattern.compile("Failure message: .*\\((?<mod>[\\w-]+)\\) (?:has failed|encountered an error)"),
            Pattern.compile("provided by '(?<mod>[\\w-]+)'"),
            Pattern.compile("Mixin apply (?:for mod \\S+ )?failed .* from mod (?<mod>[\\w-]+)"));

    private static final Pattern EXCEPTION_LINE =
            Pattern.compile("(?:^|[\\s:])(?:[a-z]\\w*\\.)+\\w*(?:Error|Exception)\\b");

    /** Classes only the game has. */
    private static final Pattern CLIENT_CLASS =
            Pattern.compile("org[/.]lwjgl|net[/.]minecraft[/.]client|com[/.]mojang[/.]blaze3d|dist DEDICATED_SERVER");

    /** A stack frame that names its module (NeoForge) or its jar (Forge). */
    private static final List<Pattern> FRAME_MODS = List.of(
            Pattern.compile("^\\s*at (?:[A-Z][A-Z -]*/)?(?<mod>[\\w.-]+)@"),
            Pattern.compile("^\\s*at .*\\[(?<mod>[^\\]/]+\\.jar)"));

    private final ModJarReader modJarReader = new ModJarReader();

    /**
     * @param logLine a line of the container's log
     * @return true when it says the game server ended
     */
    public boolean isServerEndedLine(final String logLine) {
        return SERVER_ENDED_LINE.matcher(cleanLine(logLine)).find();
    }

    /**
     * @param logLines     the log since Start
     * @param pack         the pack the server runs, built here
     * @param serverFiles  the zip it was started from
     * @param leftOutJars  the jars of the mods that were left out, as far as they are known
     * @return what went wrong, or empty when the log doesn't point to a mod; never throws
     */
    public Optional<StartFailure> diagnose(
            final List<String> logLines,
            final ResolvedPack pack,
            final Path serverFiles,
            final Map<ModReference, Path> leftOutJars) {
        Objects.requireNonNull(logLines, "logLines");
        Objects.requireNonNull(pack, "pack");
        final List<String> lines = findLastStart(logLines);
        final Map<String, ModReference> serverMods = indexServerMods(pack, serverFiles);
        return findMissingMods(lines, serverMods, leftOutJars)
                .or(() -> findNamedMod(lines, serverMods))
                .or(() -> findModInStackTrace(lines, serverMods));
    }

    private static List<String> findLastStart(final List<String> logLines) {
        final List<String> lines = logLines.stream().map(StartFailureService::cleanLine).toList();
        int endIndex = lines.size() - 1;
        while (endIndex > 0 && !SERVER_ENDED_LINE.matcher(lines.get(endIndex)).find()) {
            endIndex--;
        }
        int startIndex = Math.max(endIndex, 0);
        while (startIndex > 0 && !lines.get(startIndex).contains(START_LINE)) {
            startIndex--;
        }
        return lines.subList(startIndex, lines.size());
    }

    private static String cleanLine(final String logLine) {
        return COLOUR_CODES.matcher(logLine).replaceAll("");
    }

    private Optional<StartFailure> findMissingMods(
            final List<String> lines,
            final Map<String, ModReference> serverMods,
            final Map<ModReference, Path> leftOutJars) {
        final Map<String, Set<String>> needingByMissing = new LinkedHashMap<>();
        for (final String line : lines) {
            for (final Pattern missingLine : MISSING_MOD_LINES) {
                final Matcher matcher = missingLine.matcher(line);
                if (matcher.find()) {
                    needingByMissing.computeIfAbsent(normalizeName(matcher.group("missing")),
                            ignoredName -> new LinkedHashSet<>()).add(normalizeName(matcher.group("needing")));
                }
            }
        }
        if (needingByMissing.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, ModReference> leftOutMods = new LinkedHashMap<>();
        leftOutJars.forEach((mod, jarFile) -> modJarReader.readJar(jarFile).names()
                .forEach(name -> leftOutMods.putIfAbsent(normalizeName(name), mod)));
        final List<ModReference> modsToPutBack = needingByMissing.keySet().stream()
                .filter(leftOutMods::containsKey)
                .map(leftOutMods::get)
                .distinct()
                .toList();
        if (!modsToPutBack.isEmpty()) {
            return Optional.of(new StartFailure(StartFailure.Fix.PUT_BACK, modsToPutBack,
                    joinNames(modsToPutBack) + (modsToPutBack.size() == 1 ? " was" : " were")
                            + " left out, but other mods on the server need "
                            + (modsToPutBack.size() == 1 ? "it." : "them.")));
        }
        final List<ModReference> needingMods = needingByMissing.values().stream()
                .flatMap(Set::stream)
                .filter(serverMods::containsKey)
                .map(serverMods::get)
                .distinct()
                .toList();
        return needingMods.isEmpty()
                ? Optional.empty()
                : Optional.of(new StartFailure(StartFailure.Fix.LEAVE_OUT, needingMods,
                        joinNames(needingMods) + (needingMods.size() == 1 ? " needs " : " need ")
                                + String.join(", ", needingByMissing.keySet())
                                + ", which your instance doesn't have."));
    }

    private static Optional<StartFailure> findNamedMod(
            final List<String> lines, final Map<String, ModReference> serverMods) {
        for (final Pattern namedModLine : NAMED_MOD_LINES) {
            for (final String line : lines) {
                final Matcher matcher = namedModLine.matcher(line);
                if (matcher.find() && serverMods.containsKey(normalizeName(matcher.group("mod")))) {
                    return Optional.of(createLeaveOut(serverMods.get(normalizeName(matcher.group("mod"))),
                            lines.stream().anyMatch(StartFailureService::isClientClassError)));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Looks under the errors about the game's own classes first, then under every other one,
     * the last first: that is the one the server ended on.
     */
    private static Optional<StartFailure> findModInStackTrace(
            final List<String> lines, final Map<String, ModReference> serverMods) {
        final List<Integer> errorIndexes = new ArrayList<>();
        for (int lineIndex = lines.size() - 1; lineIndex >= 0; lineIndex--) {
            if (EXCEPTION_LINE.matcher(lines.get(lineIndex)).find()) {
                errorIndexes.add(lineIndex);
            }
        }
        return Stream.concat(
                        errorIndexes.stream().filter(index -> isClientClassError(lines.get(index))),
                        errorIndexes.stream().filter(index -> !isClientClassError(lines.get(index))))
                .flatMap(index -> findModInFrames(lines, index + 1, serverMods)
                        .map(mod -> createLeaveOut(mod, isClientClassError(lines.get(index))))
                        .stream())
                .findFirst();
    }

    private static Optional<ModReference> findModInFrames(
            final List<String> lines, final int firstFrameIndex, final Map<String, ModReference> serverMods) {
        for (int lineIndex = firstFrameIndex; lineIndex < lines.size(); lineIndex++) {
            final String line = lines.get(lineIndex);
            if (!line.stripLeading().startsWith("at ")) {
                return Optional.empty();
            }
            for (final Pattern frameMod : FRAME_MODS) {
                final Matcher matcher = frameMod.matcher(line);
                if (matcher.find() && serverMods.containsKey(normalizeName(matcher.group("mod")))) {
                    return Optional.of(serverMods.get(normalizeName(matcher.group("mod"))));
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isClientClassError(final String line) {
        return EXCEPTION_LINE.matcher(line).find() && CLIENT_CLASS.matcher(line).find();
    }

    private static StartFailure createLeaveOut(final ModReference mod, final boolean needsTheGame) {
        return new StartFailure(StartFailure.Fix.LEAVE_OUT, List.of(mod), needsTheGame
                ? mod.displayName() + " only works in the game, not on a server."
                : "The log points to " + mod.displayName() + ".");
    }

    /** Every name a log can use for a mod of the zip: its IDs, its modules and its file name. */
    private Map<String, ModReference> indexServerMods(final ResolvedPack pack, final Path serverFiles) {
        final Map<String, ModReference> modsByKey = pack.serverMods().stream().collect(Collectors.toMap(
                ServerFilesBuildService::createModKey, mod -> mod, (first, second) -> first));
        final Map<String, ModReference> modsByName = new LinkedHashMap<>();
        try (ZipFile zipFile = new ZipFile(serverFiles.toFile())) {
            for (final ZipEntry entry : zipFile.stream().toList()) {
                final ModReference mod = entry.getComment() == null ? null : modsByKey.get(entry.getComment());
                if (mod == null) {
                    continue;
                }
                modsByName.put(normalizeName(entry.getName().substring(entry.getName().lastIndexOf('/') + 1)), mod);
                try (InputStream jarStream = zipFile.getInputStream(entry)) {
                    modJarReader.readJar(jarStream).names()
                            .forEach(name -> modsByName.putIfAbsent(normalizeName(name), mod));
                }
            }
        } catch (final IOException unreadableZip) {
            // Without the zip no name can be matched, and the owner reads the log themselves.
        }
        return modsByName;
    }

    private static String normalizeName(final String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static String joinNames(final List<ModReference> mods) {
        return mods.stream().map(ModReference::displayName).collect(Collectors.joining(", "));
    }
}
