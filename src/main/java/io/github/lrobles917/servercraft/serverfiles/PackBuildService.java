package io.github.lrobles917.servercraft.serverfiles;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.instance.InstalledMod;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.InstanceReaderService;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModReview;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.pack.ServerFiles;
import io.github.lrobles917.servercraft.profile.ProfileEntry;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;

/**
 * Turns the owner's confirmed list of mods into a pack a server can run (#43). Nothing is
 * built while a mod of the instance isn't in that list.
 */
public final class PackBuildService implements Service {

    private final ProfileStoreService profileStore;
    private final ModClassificationService modClassificationService;
    private final PackResolutionService packResolutionService;
    private final ServerFilesBuildService buildService;

    /**
     * @param profileStore             the saved servers, whose zips are kept
     * @param modClassificationService keeps the owner's answers about mods
     * @param buildService             writes the zips
     */
    public PackBuildService(
            final ProfileStoreService profileStore,
            final ModClassificationService modClassificationService,
            final ServerFilesBuildService buildService) {
        this.profileStore = Objects.requireNonNull(profileStore, "profileStore");
        this.modClassificationService = Objects.requireNonNull(modClassificationService, "modClassificationService");
        this.packResolutionService = new PackResolutionService(modClassificationService);
        this.buildService = Objects.requireNonNull(buildService, "buildService");
    }

    /**
     * @param instanceDirectory the CurseForge instance
     * @param pack              the pack, still without server files
     * @param confirmedSides    the side the owner confirmed for each project ID
     * @return the pack to store with a server, or a readable error; never throws
     */
    public OperationResult<PackBuild> buildPack(
            final Path instanceDirectory, final ResolvedPack pack, final Map<Integer, ModSide> confirmedSides) {
        return new InstanceReaderService(instanceDirectory).readInstance()
                .flatMap(instance -> packResolutionService.createModReview(instanceDirectory)
                        .flatMap(review -> buildPack(instance, pack, review, confirmedSides)));
    }

    /**
     * Builds the zip, then remembers the owner's answers.
     *
     * @param instance       the CurseForge instance
     * @param pack           the pack resolved from it
     * @param review         what was suggested to the owner
     * @param confirmedSides the side the owner confirmed for each project ID
     * @return the pack to store with a server, or a readable error; never throws
     */
    OperationResult<PackBuild> buildPack(
            final InstanceInfo instance,
            final ResolvedPack pack,
            final ModReview review,
            final Map<Integer, ModSide> confirmedSides) {
        final List<ModReference> unconfirmedMods = instance.installedMods().stream()
                .map(InstalledMod::reference)
                .filter(mod -> !confirmedSides.containsKey(mod.projectId()))
                .toList();
        if (!unconfirmedMods.isEmpty()) {
            return OperationResult.failure(PackResolutionService.createUnknownModsError(unconfirmedMods));
        }
        deleteUnusedZips();
        final ResolvedPack confirmedPack = pack.withConfirmedSides(confirmedSides);
        return buildService.buildServerFiles(instance, confirmedPack).flatMap(built ->
                modClassificationService.saveOwnerSides(review.findAnswersToKeep(confirmedSides))
                        .map(ignoredSave -> new PackBuild(
                                confirmedPack.withServerFiles(built.serverFiles()), built.extraJarNames())));
    }

    /**
     * Deletes the zips no saved server uses. When a server can't be read, its zip isn't
     * known either, so they all stay.
     */
    public void deleteUnusedZips() {
        final OperationResult<List<ProfileEntry>> serversResult = profileStore.listProfiles();
        if (serversResult.isSuccess()
                && serversResult.getValue().stream().allMatch(entry -> entry.profileResult().isSuccess())) {
            buildService.deleteUnusedZips(serversResult.getValue().stream()
                    .map(entry -> entry.profileResult().getValue().getPackDefinition().serverFiles())
                    .filter(ServerFiles::isBuiltHere)
                    .toList());
        }
    }
}
