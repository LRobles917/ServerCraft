package io.github.lrobles917.servercraft.instance;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonSyntaxException;
import io.github.lrobles917.servercraft.json.JsonValue;
import io.github.lrobles917.servercraft.pack.ModSide;

/**
 * Reads what a mod's jar says about itself: {@code neoforge.mods.toml} or {@code mods.toml}
 * for NeoForge and Forge, {@code fabric.mod.json} for Fabric, {@code quilt.mod.json} for
 * Quilt. Of the signals ServerCraft has, this one is right most often (#38).
 *
 * <p>Only the few TOML lines it needs are understood. A jar that can't be read says nothing.
 */
public final class ModJarReader {

    private static final List<String> TOML_FILE_NAMES =
            List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml");
    private static final String FABRIC_FILE_NAME = "fabric.mod.json";
    private static final String QUILT_FILE_NAME = "quilt.mod.json";
    private static final String JAR_MANIFEST_FILE_NAME = "META-INF/MANIFEST.MF";

    /** The mods every mod depends on, whose side says which side the mod itself is for. */
    private static final Set<String> PLATFORM_MOD_IDS = Set.of("minecraft", "forge", "neoforge");

    private static final Pattern TABLE_LINE = Pattern.compile("^\\[\\[?\\s*([^\\]]+?)\\s*]]?");
    private static final Pattern VALUE_LINE =
            Pattern.compile("^\"?([A-Za-z]+)\"?\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|(true|false)\\b)");
    private static final Pattern LONG_TEXT_MARK = Pattern.compile("\"\"\"|'''");

    /**
     * @param jarFile a mod's jar
     * @return what it says about itself; never throws
     */
    public ModJarInfo readJar(final Path jarFile) {
        try (ZipFile jar = new ZipFile(jarFile.toFile())) {
            final List<JarText> texts = new ArrayList<>();
            for (final String fileName : getReadFileNames()) {
                final ZipEntry entry = jar.getEntry(fileName);
                if (entry != null) {
                    try (InputStream entryStream = jar.getInputStream(entry)) {
                        texts.add(new JarText(fileName, readText(entryStream)));
                    }
                }
            }
            return createInfo(texts);
        } catch (final IOException | RuntimeException unreadableJar) {
            return ModJarInfo.NOTHING_KNOWN;
        }
    }

    /**
     * @param jarStream a mod's jar inside another file, read to its end but not closed
     * @return what it says about itself; never throws
     */
    public ModJarInfo readJar(final InputStream jarStream) {
        try {
            final ZipInputStream jar = new ZipInputStream(jarStream);
            final List<JarText> texts = new ArrayList<>();
            for (ZipEntry entry = jar.getNextEntry(); entry != null; entry = jar.getNextEntry()) {
                if (getReadFileNames().contains(entry.getName())) {
                    texts.add(new JarText(entry.getName(), readText(jar)));
                }
            }
            return createInfo(texts);
        } catch (final IOException | RuntimeException unreadableJar) {
            return ModJarInfo.NOTHING_KNOWN;
        }
    }

    /** One of the files that describe the mod, with its text. */
    private record JarText(String fileName, String text) {
    }

    private static List<String> getReadFileNames() {
        return Stream.concat(
                TOML_FILE_NAMES.stream(),
                Stream.of(FABRIC_FILE_NAME, QUILT_FILE_NAME, JAR_MANIFEST_FILE_NAME)).toList();
    }

    private static String readText(final InputStream textStream) throws IOException {
        return new String(textStream.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static ModJarInfo createInfo(final List<JarText> texts) throws IOException {
        final Set<String> names = new HashSet<>();
        Optional<ModSide> side = Optional.empty();
        // Newer NeoForge jars can carry the old file too; the first in the list counts.
        final Optional<JarText> tomlText = TOML_FILE_NAMES.stream()
                .flatMap(fileName -> texts.stream().filter(text -> text.fileName().equals(fileName)))
                .findFirst();
        if (tomlText.isPresent()) {
            side = readToml(tomlText.get().text(), names);
        }
        for (final JarText text : texts) {
            switch (text.fileName()) {
                case FABRIC_FILE_NAME -> side = side.or(() -> readFabric(text.text(), names));
                case QUILT_FILE_NAME -> side = side.or(() -> readQuilt(text.text(), names));
                case JAR_MANIFEST_FILE_NAME -> Optional.ofNullable(new Manifest(
                                new java.io.ByteArrayInputStream(text.text().getBytes(StandardCharsets.UTF_8)))
                                .getMainAttributes().getValue("Automatic-Module-Name"))
                        .ifPresent(moduleName -> addName(names, moduleName));
                default -> {
                    // The TOML file was read above.
                }
            }
        }
        return new ModJarInfo(names, side);
    }

    private static void addName(final Set<String> names, final String name) {
        if (!name.isBlank() && !name.contains("${")) {
            names.add(name.trim().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * A mod is only for clients when it says so, or when it needs Minecraft and its loader
     * only there.
     */
    private static Optional<ModSide> readToml(final String tomlText, final Set<String> names) {
        final List<String> platformSides = new ArrayList<>();
        boolean isClientOnly = false;
        String tableName = "";
        String dependencyId = "";
        String dependencySide = "BOTH";
        boolean isInsideLongText = false;
        for (final String rawLine : (tomlText + "\n[end]").split("\\R")) {
            final String line = rawLine.strip();
            final long longTextMarks = LONG_TEXT_MARK.matcher(line).results().count();
            if (isInsideLongText || line.startsWith("#")) {
                isInsideLongText ^= isInsideLongText && longTextMarks % 2 == 1;
                continue;
            }
            isInsideLongText = longTextMarks % 2 == 1;
            final Matcher tableMatcher = TABLE_LINE.matcher(line);
            if (tableMatcher.find()) {
                if (PLATFORM_MOD_IDS.contains(dependencyId)) {
                    platformSides.add(dependencySide);
                }
                tableName = tableMatcher.group(1);
                dependencyId = "";
                dependencySide = "BOTH";
                continue;
            }
            final Matcher valueMatcher = VALUE_LINE.matcher(line);
            if (!valueMatcher.find()) {
                continue;
            }
            final String value = Stream.of(2, 3, 4).map(valueMatcher::group)
                    .filter(java.util.Objects::nonNull).findFirst().orElse("");
            switch (valueMatcher.group(1)) {
                case "clientSideOnly" -> isClientOnly |= tableName.isEmpty() && value.equals("true");
                case "modId" -> {
                    if (tableName.equals("mods")) {
                        addName(names, value);
                    } else if (tableName.startsWith("dependencies")) {
                        dependencyId = value;
                    }
                }
                case "side" -> dependencySide = value.toUpperCase(Locale.ROOT);
                default -> {
                    // Not about names or sides.
                }
            }
        }
        if (isClientOnly || isEverySide(platformSides, "CLIENT")) {
            return Optional.of(ModSide.CLIENT);
        }
        return isEverySide(platformSides, "SERVER") ? Optional.of(ModSide.SERVER) : Optional.empty();
    }

    private static boolean isEverySide(final List<String> sides, final String wantedSide) {
        return !sides.isEmpty() && sides.stream().allMatch(wantedSide::equals);
    }

    private static Optional<ModSide> readFabric(final String jsonText, final Set<String> names) {
        final Optional<JsonObject> root = parseObject(jsonText);
        root.flatMap(object -> findText(object, "id")).ifPresent(modId -> addName(names, modId));
        return root.flatMap(object -> findText(object, "environment")).flatMap(ModJarReader::readEnvironment);
    }

    private static Optional<ModSide> readQuilt(final String jsonText, final Set<String> names) {
        final Optional<JsonObject> root = parseObject(jsonText);
        root.flatMap(object -> findObject(object, "quilt_loader"))
                .flatMap(loader -> findText(loader, "id"))
                .ifPresent(modId -> addName(names, modId));
        return root.flatMap(object -> findObject(object, "minecraft"))
                .flatMap(minecraft -> findText(minecraft, "environment"))
                .flatMap(ModJarReader::readEnvironment);
    }

    private static Optional<ModSide> readEnvironment(final String environment) {
        return switch (environment) {
            case "client" -> Optional.of(ModSide.CLIENT);
            case "server", "dedicated_server" -> Optional.of(ModSide.SERVER);
            default -> Optional.empty();
        };
    }

    private static Optional<JsonObject> parseObject(final String jsonText) {
        try {
            final JsonValue root = JsonParser.parse(jsonText);
            return root instanceof JsonObject object ? Optional.of(object) : Optional.empty();
        } catch (final JsonSyntaxException looseJson) {
            return Optional.empty();
        }
    }

    private static Optional<JsonObject> findObject(final JsonObject object, final String memberName) {
        return object.getValue(memberName).filter(JsonObject.class::isInstance).map(JsonObject.class::cast);
    }

    private static Optional<String> findText(final JsonObject object, final String memberName) {
        return object.getValue(memberName)
                .filter(JsonString.class::isInstance)
                .map(value -> ((JsonString) value).value());
    }
}
