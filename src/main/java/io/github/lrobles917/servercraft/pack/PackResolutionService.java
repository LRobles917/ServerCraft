package io.github.lrobles917.servercraft.pack;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.InstanceReaderService;

/**
 * Turns the built-in pack plus the optional instance path from the settings into
 * the pack one machine's server runs. With no instance (a friend's machine) the
 * built-in pack is the answer as-is. With an instance, its IDs and versions win —
 * they describe what is actually installed — and its added mods classified as
 * "both" or "server" join the server's install list, without duplicates. Everything else
 * (loader, Java, world types, RAM) stays the built-in pack's until #41 reads any instance.
 */
public final class PackResolutionService implements Service {

    private final ModClassificationService modClassificationService;

    /**
     * @param modClassificationService says which side each added mod belongs on
     */
    public PackResolutionService(final ModClassificationService modClassificationService) {
        this.modClassificationService =
                Objects.requireNonNull(modClassificationService, "modClassificationService");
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
     * @param instanceDirectory the owner's CurseForge instance, or empty when there is
     *                           none to read
     * @return the resolved pack, or a readable error when an instance was named but
     *         could not be used; never throws
     */
    public OperationResult<ResolvedPack> resolvePack(final Optional<Path> instanceDirectory) {
        Objects.requireNonNull(instanceDirectory, "instanceDirectory");
        final OperationResult<PackDefinition> builtInResult = new BuiltInPackSource().loadPackDefinition();
        if (builtInResult.isFailure()) {
            return OperationResult.failure(builtInResult.getError());
        }
        final PackDefinition builtInPack = builtInResult.getValue();
        if (instanceDirectory.isEmpty()) {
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
                    "Fix the instance path in the settings, or clear it to use the built-in pack."));
        }
        final OperationResult<ModClassification> classificationResult =
                modClassificationService.classifyAll(instanceResult.getValue().addedMods());
        if (classificationResult.isFailure()) {
            return OperationResult.failure(classificationResult.getError());
        }
        final InstanceInfo instance = instanceResult.getValue();
        final ModClassification classification = classificationResult.getValue();

        final List<ModReference> serverMods = new ArrayList<>(builtInPack.bothSidesMods());
        appendWithoutDuplicates(serverMods, classification.getModsForSide(ModSide.BOTH));
        appendWithoutDuplicates(serverMods, classification.getModsForSide(ModSide.SERVER));

        final ServerFiles serverFiles =
                instance.serverFilesFileId() == builtInPack.serverFiles().fileId()
                        ? builtInPack.serverFiles()
                        : ServerFiles.createFromFileId(instance.serverFilesFileId());
        final PackDefinition resolvedDefinition = new PackDefinition(
                instance.packProjectId(),
                instance.packFileId(),
                serverFiles,
                instance.packName(),
                instance.packVersion(),
                instance.minecraftVersion(),
                builtInPack.modLoader(),
                instance.forgeVersion(),
                builtInPack.javaVersion(),
                builtInPack.bothSidesMods(),
                builtInPack.ownWorldTypes(),
                builtInPack.memoryGuidance(),
                builtInPack.hasVoiceChat());
        return OperationResult.success(new ResolvedPack(resolvedDefinition, serverMods,
                classificationResult.getValue().unknownMods()));
    }

    private static void appendWithoutDuplicates(
            final List<ModReference> target, final List<ModReference> additions) {
        for (final ModReference addition : additions) {
            if (target.stream().noneMatch(mod -> mod.projectId() == addition.projectId())) {
                target.add(addition);
            }
        }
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
