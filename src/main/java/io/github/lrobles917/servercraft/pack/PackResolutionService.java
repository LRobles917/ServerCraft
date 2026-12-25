package io.github.lrobles917.servercraft.pack;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.download.JavaVersionService;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.InstanceReaderService;
import io.github.lrobles917.servercraft.settings.MemoryGuidance;

/**
 * Works out what a server runs from where its pack comes from: a CurseForge instance on
 * this PC, or, with none, the pack built into ServerCraft. The instance's added mods
 * sorted as "both" or "server" join the server's install list, without duplicates.
 *
 * <p>This happens once, when the pack is chosen. The answer is stored with the server
 * (#41), so starting it needs neither the instance nor an answer from Mojang.
 */
public final class PackResolutionService implements Service {

    private final ModClassificationService modClassificationService;
    private final Function<String, OperationResult<Integer>> javaVersionFinder;

    /**
     * Asks Mojang which Java a Minecraft version needs.
     *
     * @param modClassificationService says which side each added mod belongs on
     */
    public PackResolutionService(final ModClassificationService modClassificationService) {
        this(modClassificationService, new JavaVersionService()::findJavaVersion);
    }

    /**
     * @param modClassificationService says which side each added mod belongs on
     * @param javaVersionFinder        the Java version a Minecraft version needs, injectable
     *                                 for tests
     */
    public PackResolutionService(
            final ModClassificationService modClassificationService,
            final Function<String, OperationResult<Integer>> javaVersionFinder) {
        this.modClassificationService =
                Objects.requireNonNull(modClassificationService, "modClassificationService");
        this.javaVersionFinder = Objects.requireNonNull(javaVersionFinder, "javaVersionFinder");
    }

    /**
     * @param configDirectory ServerCraft's config folder, which may hold the owner's
     *                        {@code mod-sides.json}
     * @return the service the app uses, with the owner's list over the built-in one
     */
    public static PackResolutionService createForConfigDirectory(final Path configDirectory) {
        Objects.requireNonNull(configDirectory, "configDirectory");
        return new PackResolutionService(new ModClassificationService(Optional.of(
                configDirectory.resolve(ModClassificationService.OWNER_SIDES_FILE_NAME))));
    }

    /**
     * @param instanceDirectory the CurseForge instance to take the pack from, or empty for
     *                          the built-in pack
     * @return the resolved pack, or a readable error when an instance was named but
     *         could not be used; never throws
     */
    public OperationResult<ResolvedPack> resolvePack(final Optional<Path> instanceDirectory) {
        Objects.requireNonNull(instanceDirectory, "instanceDirectory");
        if (instanceDirectory.isEmpty()) {
            final PackDefinition builtInPack = BuiltInPackSource.getPackDefinition();
            return OperationResult.success(new ResolvedPack(
                    builtInPack, builtInPack.bothSidesMods(), List.of()));
        }
        final OperationResult<InstanceInfo> instanceResult =
                new InstanceReaderService(instanceDirectory.get()).readInstance();
        if (instanceResult.isFailure()) {
            return OperationResult.failure(new UserFacingError(
                    "CurseForge instance could not be read",
                    instanceResult.getError().getErrorMessage(),
                    instanceResult.getError().getTechnicalDetail(),
                    instanceResult.getError().getSuggestedAction()
                            + " Or choose the built-in pack in Settings."));
        }
        final InstanceInfo instance = instanceResult.getValue();
        final PackDefinition builtInPack = BuiltInPackSource.getPackDefinition();
        // Known without asking, so the built-in pack's version works with no connection.
        final OperationResult<Integer> javaVersionResult =
                instance.minecraftVersion().equals(builtInPack.minecraftVersion())
                        ? OperationResult.success(builtInPack.javaVersion())
                        : javaVersionFinder.apply(instance.minecraftVersion());
        return javaVersionResult.flatMap(javaVersion -> resolveInstance(instance, javaVersion));
    }

    /**
     * @param instance    what an instance says it runs
     * @param javaVersion the Java its Minecraft version needs
     * @return the resolved pack, or a readable error when it has no server files or the
     *         mod lists can't be read; never throws
     */
    public OperationResult<ResolvedPack> resolveInstance(final InstanceInfo instance, final int javaVersion) {
        Objects.requireNonNull(instance, "instance");
        if (instance.serverFilesFileId().isEmpty()) {
            return OperationResult.failure(new UserFacingError(
                    "No server files for this pack",
                    instance.packProjectId() == 0
                            ? instance.packName() + " is a profile you put together, so there are no server files"
                                    + " to download for it."
                            : "The author of " + instance.packName() + " published no server files for this version.",
                    "",
                    "ServerCraft can't build them itself yet. Choose another pack."));
        }
        return modClassificationService.classifyAll(instance.addedMods())
                .map(classification -> createResolvedPack(instance, javaVersion, classification));
    }

    private static ResolvedPack createResolvedPack(
            final InstanceInfo instance, final int javaVersion, final ModClassification classification) {
        final PackDefinition builtInPack = BuiltInPackSource.getPackDefinition();
        // Another version of the built-in pack keeps what ServerCraft knows about it.
        final boolean isBuiltInPack = instance.packProjectId() == builtInPack.packProjectId();
        final int serverFilesFileId = instance.serverFilesFileId().getAsInt();
        final PackDefinition definition = new PackDefinition(
                instance.packProjectId(),
                instance.packFileId(),
                serverFilesFileId == builtInPack.serverFiles().fileId()
                        ? builtInPack.serverFiles()
                        : ServerFiles.createFromFileId(serverFilesFileId),
                instance.packName(),
                instance.packVersion(),
                instance.minecraftVersion(),
                instance.modLoader(),
                instance.modLoaderVersion(),
                javaVersion,
                isBuiltInPack ? builtInPack.bothSidesMods() : List.of(),
                isBuiltInPack ? builtInPack.ownWorldTypes() : List.of(),
                isBuiltInPack ? builtInPack.memoryGuidance() : createMemoryGuidance(instance),
                instance.hasVoiceChat() || isBuiltInPack);
        // Keyed by project: the version in the instance is the one the players have.
        final Map<Integer, ModReference> serverMods = new LinkedHashMap<>();
        Stream.of(
                definition.bothSidesMods(),
                classification.getModsForSide(ModSide.BOTH),
                classification.getModsForSide(ModSide.SERVER))
                .flatMap(List::stream)
                .forEach(mod -> serverMods.put(mod.projectId(), mod));
        return new ResolvedPack(definition, List.copyOf(serverMods.values()), classification.unknownMods());
    }

    private static MemoryGuidance createMemoryGuidance(final InstanceInfo instance) {
        return instance.recommendedMemoryMegabytes().isPresent()
                ? MemoryGuidance.createFromRecommendation(
                        instance.packName(), instance.recommendedMemoryMegabytes().getAsInt())
                : MemoryGuidance.createDefault();
    }

    /**
     * @param unknownMods added mods no side list mentions
     * @return the error that asks the owner to classify them, never a guess
     */
    public static UserFacingError createUnknownModsError(final List<ModReference> unknownMods) {
        final String unknownNames = unknownMods.stream()
                .map(unknownMod -> unknownMod.displayName() + " (" + unknownMod.projectId() + ")")
                .collect(Collectors.joining(", "));
        return new UserFacingError(
                "Mods need classifying",
                "ServerCraft doesn't know whether the server needs these mods you added: "
                        + unknownNames + ".",
                "",
                "Open Settings in ServerCraft and choose Save and continue; it asks about each one.");
    }
}
