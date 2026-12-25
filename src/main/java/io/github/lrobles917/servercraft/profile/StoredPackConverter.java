package io.github.lrobles917.servercraft.profile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.json.JsonArray;
import io.github.lrobles917.servercraft.json.JsonBoolean;
import io.github.lrobles917.servercraft.json.JsonNull;
import io.github.lrobles917.servercraft.json.JsonNumber;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonString;
import io.github.lrobles917.servercraft.json.JsonValue;
import io.github.lrobles917.servercraft.pack.ModLoader;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.pack.ServerFiles;
import io.github.lrobles917.servercraft.settings.MemoryGuidance;
import io.github.lrobles917.servercraft.settings.WorldType;

/**
 * Turns the pack a server runs into the {@code pack} part of its {@code profile.json}, and
 * back (#41). Everything the start needs is in there, so it needs no CurseForge instance.
 */
final class StoredPackConverter {

    /**
     * @param pack the pack a server runs, with every added mod sorted
     * @return it as JSON
     */
    static JsonObject createJsonObject(final ResolvedPack pack) {
        final PackDefinition definition = pack.definition();
        final Map<String, JsonValue> serverFiles = new LinkedHashMap<>();
        serverFiles.put("fileId", createNumber(definition.serverFiles().fileId()));
        serverFiles.put("sha1", definition.serverFiles().sha1()
                .<JsonValue>map(JsonString::new)
                .orElse(new JsonNull()));
        serverFiles.put("sizeBytes", definition.serverFiles().sizeBytes().isPresent()
                ? createNumber(definition.serverFiles().sizeBytes().getAsLong())
                : new JsonNull());
        final MemoryGuidance guidance = definition.memoryGuidance();
        final Map<String, JsonValue> memory = new LinkedHashMap<>();
        memory.put("smallestSuggestionGigabytes", createNumber(guidance.smallestSuggestionGigabytes()));
        memory.put("largestSuggestionGigabytes", createNumber(guidance.largestSuggestionGigabytes()));
        memory.put("warnBelowGigabytes", createNumber(guidance.warnBelowGigabytes()));
        memory.put("lowMemoryWarning", new JsonString(guidance.lowMemoryWarning()));
        memory.put("containerOverheadGigabytes", createNumber(guidance.containerOverheadGigabytes()));

        final Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("name", new JsonString(definition.packName()));
        members.put("version", new JsonString(definition.packVersion()));
        members.put("projectId", createNumber(definition.packProjectId()));
        members.put("fileId", createNumber(definition.packFileId()));
        members.put("serverFiles", new JsonObject(serverFiles));
        members.put("minecraftVersion", new JsonString(definition.minecraftVersion()));
        members.put("modLoader", new JsonString(definition.modLoader().getDisplayName()));
        members.put("modLoaderVersion", new JsonString(definition.modLoaderVersion()));
        members.put("javaVersion", createNumber(definition.javaVersion()));
        members.put("serverMods", createModArray(pack.serverMods()));
        if (!pack.leftOutMods().isEmpty()) {
            members.put("leftOutMods", createModArray(pack.leftOutMods()));
        }
        members.put("bothSidesMods", createModArray(definition.bothSidesMods()));
        members.put("worldTypes", new JsonArray(definition.ownWorldTypes().stream()
                .<JsonValue>map(worldType -> new JsonString(worldType.settingsName()))
                .toList()));
        members.put("memory", new JsonObject(memory));
        members.put("hasVoiceChat", new JsonBoolean(definition.hasVoiceChat()));
        return new JsonObject(members);
    }

    /**
     * @param packObject the {@code pack} part of a {@code profile.json}
     * @return the pack, or empty when a value is missing or wrong
     */
    static Optional<ResolvedPack> readPack(final JsonObject packObject) {
        try {
            final JsonObject serverFiles = requireObject(packObject, "serverFiles");
            final JsonObject memory = requireObject(packObject, "memory");
            final PackDefinition definition = new PackDefinition(
                    requireInt(packObject, "projectId"),
                    requireInt(packObject, "fileId"),
                    new ServerFiles(
                            requireInt(serverFiles, "fileId"),
                            serverFiles.getValue("sha1")
                                    .filter(JsonString.class::isInstance)
                                    .map(sha1 -> ((JsonString) sha1).value()),
                            serverFiles.getValue("sizeBytes")
                                    .filter(JsonNumber.class::isInstance)
                                    .map(size -> OptionalLong.of(((JsonNumber) size).longValue()))
                                    .orElse(OptionalLong.empty())),
                    requireText(packObject, "name"),
                    requireText(packObject, "version"),
                    requireText(packObject, "minecraftVersion"),
                    ModLoader.findByManifestId(requireText(packObject, "modLoader")).orElseThrow(),
                    requireText(packObject, "modLoaderVersion"),
                    requireInt(packObject, "javaVersion"),
                    readMods(packObject, "bothSidesMods"),
                    requireArray(packObject, "worldTypes").values().stream()
                            .map(worldType -> WorldType.parse(((JsonString) worldType).value()).orElseThrow())
                            .toList(),
                    new MemoryGuidance(
                            requireInt(memory, "smallestSuggestionGigabytes"),
                            requireInt(memory, "largestSuggestionGigabytes"),
                            requireInt(memory, "warnBelowGigabytes"),
                            requireText(memory, "lowMemoryWarning"),
                            requireInt(memory, "containerOverheadGigabytes")),
                    ((JsonBoolean) requireValue(packObject, "hasVoiceChat")).value());
            return Optional.of(new ResolvedPack(
                    definition,
                    readMods(packObject, "serverMods"),
                    List.of(),
                    packObject.getValue("leftOutMods").isPresent()
                            ? readMods(packObject, "leftOutMods") : List.of()));
        } catch (final RuntimeException missingOrWrongValue) {
            // Any missing value, wrong type or impossible number: the caller says which file.
            return Optional.empty();
        }
    }

    private static JsonArray createModArray(final List<ModReference> mods) {
        return new JsonArray(mods.stream().<JsonValue>map(mod -> {
            final Map<String, JsonValue> members = new LinkedHashMap<>();
            members.put("projectId", createNumber(mod.projectId()));
            members.put("fileId", createNumber(mod.fileId()));
            members.put("name", new JsonString(mod.displayName()));
            return new JsonObject(members);
        }).toList());
    }

    private static List<ModReference> readMods(final JsonObject object, final String memberName) {
        return requireArray(object, memberName).values().stream()
                .map(JsonObject.class::cast)
                .map(mod -> new ModReference(
                        requireInt(mod, "projectId"), requireInt(mod, "fileId"), requireText(mod, "name")))
                .toList();
    }

    private static JsonNumber createNumber(final long number) {
        return new JsonNumber(String.valueOf(number));
    }

    private static JsonValue requireValue(final JsonObject object, final String memberName) {
        return object.getValue(memberName).orElseThrow();
    }

    private static JsonObject requireObject(final JsonObject object, final String memberName) {
        return (JsonObject) requireValue(object, memberName);
    }

    private static JsonArray requireArray(final JsonObject object, final String memberName) {
        return (JsonArray) requireValue(object, memberName);
    }

    private static int requireInt(final JsonObject object, final String memberName) {
        return ((JsonNumber) requireValue(object, memberName)).intValue();
    }

    private static String requireText(final JsonObject object, final String memberName) {
        return ((JsonString) requireValue(object, memberName)).value();
    }

    private StoredPackConverter() {
        throw new AssertionError("not instantiable");
    }
}
