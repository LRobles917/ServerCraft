package io.github.lrobles917.servercraft.pack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.instance.InstalledMod;
import io.github.lrobles917.servercraft.instance.ModJarReader;
import io.github.lrobles917.servercraft.json.JsonArray;
import io.github.lrobles917.servercraft.json.JsonObject;
import io.github.lrobles917.servercraft.json.JsonParser;
import io.github.lrobles917.servercraft.json.JsonString;

/**
 * Suggests which side each mod of an instance belongs on (#43). The first signal that says
 * something wins, in the order they proved right against two packs' official server files
 * (#38): the owner's answers, ServerCraft's list, the mod's jar, the server image's list of
 * client mods, CurseForge's tags. With no signal a mod goes on the server, where a mod too
 * many rarely hurts.
 */
public final class ModSideSuggestionService implements Service {

    /** The server image's list of mods for players only, by their name in CurseForge addresses. */
    private static final String CLIENT_SLUGS_RESOURCE_NAME = "client-mod-slugs.json";
    private static final String CLIENT_TAG = "Client";
    private static final String SERVER_TAG = "Server";

    private final ModClassificationService modClassificationService;
    private final ModJarReader modJarReader = new ModJarReader();

    /**
     * @param modClassificationService holds the owner's answers and ServerCraft's list
     */
    public ModSideSuggestionService(final ModClassificationService modClassificationService) {
        this.modClassificationService =
                Objects.requireNonNull(modClassificationService, "modClassificationService");
    }

    /**
     * Opens every mod's jar, which takes a second or two for a big pack.
     *
     * @param instanceDirectory the instance the mods are in
     * @param mods              the mods to sort
     * @return a suggestion for each, the least certain first, then by name; or a readable
     *         error when a list can't be read; never throws
     */
    public OperationResult<List<SideSuggestion>> suggestSides(
            final Path instanceDirectory, final List<InstalledMod> mods) {
        Objects.requireNonNull(instanceDirectory, "instanceDirectory");
        Objects.requireNonNull(mods, "mods");
        return modClassificationService.loadOwnerSides().flatMap(ownerSides ->
                modClassificationService.loadBuiltInSides().flatMap(builtInSides ->
                        loadClientSlugs().map(clientSlugs -> mods.stream()
                                .map(mod -> suggestSide(
                                        instanceDirectory, mod, ownerSides, builtInSides, clientSlugs))
                                .sorted(Comparator.comparing(SideSuggestion::reason).thenComparing(
                                        suggestion -> suggestion.mod().displayName(), String.CASE_INSENSITIVE_ORDER))
                                .toList())));
    }

    private SideSuggestion suggestSide(
            final Path instanceDirectory,
            final InstalledMod mod,
            final Map<Integer, ModSide> ownerSides,
            final Map<Integer, ModSide> builtInSides,
            final Set<String> clientSlugs) {
        final int projectId = mod.reference().projectId();
        if (ownerSides.containsKey(projectId)) {
            return new SideSuggestion(mod.reference(), ownerSides.get(projectId), SideReason.OWNER);
        }
        if (builtInSides.containsKey(projectId)) {
            return new SideSuggestion(mod.reference(), builtInSides.get(projectId), SideReason.BUILT_IN_LIST);
        }
        final Optional<ModSide> jarSide = modJarReader
                .readJar(instanceDirectory.resolve("mods").resolve(mod.fileName())).side();
        if (jarSide.isPresent()) {
            return new SideSuggestion(mod.reference(), jarSide.get(), SideReason.JAR);
        }
        if (clientSlugs.contains(mod.slug())) {
            return new SideSuggestion(mod.reference(), ModSide.CLIENT, SideReason.IMAGE_LIST);
        }
        if (mod.tags().contains(SERVER_TAG)) {
            return new SideSuggestion(mod.reference(), ModSide.BOTH, SideReason.CURSEFORGE_TAGS);
        }
        return mod.tags().contains(CLIENT_TAG)
                ? new SideSuggestion(mod.reference(), ModSide.CLIENT, SideReason.CLIENT_TAG)
                : new SideSuggestion(mod.reference(), ModSide.BOTH, SideReason.NOTHING_KNOWN);
    }

    private static OperationResult<Set<String>> loadClientSlugs() {
        try (InputStream resourceStream =
                ModSideSuggestionService.class.getResourceAsStream(CLIENT_SLUGS_RESOURCE_NAME)) {
            final JsonObject root = (JsonObject) JsonParser.parse(
                    new String(resourceStream.readAllBytes(), StandardCharsets.UTF_8));
            return OperationResult.success(((JsonArray) root.getValue("slugs").orElseThrow()).values().stream()
                    .map(slug -> ((JsonString) slug).value())
                    .collect(Collectors.toSet()));
        } catch (final IOException | RuntimeException missingList) {
            return OperationResult.failure(UserFacingError.fromUnexpectedThrowable(missingList));
        }
    }
}
