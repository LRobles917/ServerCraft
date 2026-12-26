package io.github.lrobles917.servercraft.serverfiles;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.instance.InstalledMod;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.InstanceReaderService;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.pack.ServerFiles;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.server.ServerDuplicationService;
import io.github.lrobles917.servercraft.server.WorldFolderService;

/**
 * Changes the server files ServerCraft built for a saved server (#43): all of them after
 * the instance changed, or a single mod after a failed start. The next Start unpacks the
 * new zip, exactly like a downloaded one.
 */
public final class ServerRebuildService implements Service {

    private static final String MODS_FOLDER = "mods";

    private final ProfileStoreService profileStore;
    private final ModClassificationService modClassificationService;
    private final PackResolutionService packResolutionService;
    private final ServerFilesBuildService buildService;
    private final PackBuildService packBuildService;
    private final ServerDuplicationService duplicationService;
    private final WorldFolderService worldFolderService;

    /**
     * @param profileStore             the saved servers
     * @param modClassificationService keeps the owner's answers about mods
     * @param buildService             writes the zips
     * @param duplicationService       makes the safety copy
     * @param worldFolderService       measures what the copy takes
     */
    public ServerRebuildService(
            final ProfileStoreService profileStore,
            final ModClassificationService modClassificationService,
            final ServerFilesBuildService buildService,
            final ServerDuplicationService duplicationService,
            final WorldFolderService worldFolderService) {
        this.profileStore = Objects.requireNonNull(profileStore, "profileStore");
        this.modClassificationService = Objects.requireNonNull(modClassificationService, "modClassificationService");
        this.packResolutionService = new PackResolutionService(modClassificationService);
        this.buildService = Objects.requireNonNull(buildService, "buildService");
        this.packBuildService = new PackBuildService(profileStore, modClassificationService, buildService);
        this.duplicationService = Objects.requireNonNull(duplicationService, "duplicationService");
        this.worldFolderService = Objects.requireNonNull(worldFolderService, "worldFolderService");
    }

    /**
     * @param appPaths           the per-OS paths the servers live in
     * @param worldFolderService measures and copies world folders
     * @param runningCheck       whether a server runs now
     * @return the service the app uses
     */
    public static ServerRebuildService createFor(
            final AppPathsService appPaths,
            final WorldFolderService worldFolderService,
            final Supplier<OperationResult<Boolean>> runningCheck) {
        final ProfileStoreService profileStore = new ProfileStoreService(appPaths);
        final ModClassificationService modClassificationService = ModClassificationService.createForConfigDirectory(
                appPaths.getConfigDirectory());
        return new ServerRebuildService(
                profileStore,
                modClassificationService,
                new ServerFilesBuildService(appPaths.getDataDirectory()),
                new ServerDuplicationService(
                        profileStore,
                        new ProfilePackService(profileStore, new PackResolutionService(modClassificationService)),
                        worldFolderService,
                        runningCheck),
                worldFolderService);
    }

    /**
     * Reads the instance and suggests a side for every mod. Nothing is changed.
     *
     * @param serverId the server's folder name
     * @return what to show the owner, or a readable error; never throws
     */
    public OperationResult<RebuildPlan> prepareRebuild(final String serverId) {
        return loadBuiltServer(serverId).flatMap(server -> readMatchingInstance(server)
                .flatMap(instance -> packResolutionService.createModReview(instance.directory()))
                .map(review -> new RebuildPlan(server.id(), server.name(), review, Optional
                        .of(worldFolderService.measureFolder(
                                profileStore.getHostPaths(server).serverWorldDirectory()).sizeBytes())
                        .filter(sizeBytes -> sizeBytes > 0))));
    }

    /**
     * Builds the server files again and stores them with the server.
     *
     * @param plan           what the owner looked at
     * @param confirmedSides the side they confirmed for each project ID
     * @param keepsCopy      true to copy the server first, world included; it must be stopped
     * @return one line for the window, or a readable error with the server unchanged; never
     *         throws
     */
    public OperationResult<String> rebuildServer(
            final RebuildPlan plan, final Map<Integer, ModSide> confirmedSides, final boolean keepsCopy) {
        final OperationResult<ServerProfile> serverResult = loadBuiltServer(plan.serverId());
        if (serverResult.isFailure()) {
            return OperationResult.failure(serverResult.getError());
        }
        final ServerProfile server = serverResult.getValue();
        final PackDefinition definition = server.getPackDefinition();
        return readMatchingInstance(server)
                .flatMap(instance -> packResolutionService.resolveInstance(instance, definition.javaVersion())
                        .flatMap(pack -> packBuildService.buildPack(instance, pack, plan.review(), confirmedSides)))
                .flatMap(build -> (keepsCopy
                        ? duplicationService.duplicateServer(
                                server.id(), profileStore.suggestName(server.name() + " before rebuild"), true)
                        : OperationResult.success(""))
                        .flatMap(copyName -> storePack(server, build.pack()).map(ignoredSave ->
                                "Built the server files again: " + build.describe()
                                        + (copyName.isEmpty() ? "" : " The old one is kept as " + copyName + "."))));
    }

    /**
     * Takes mods off a server, after they stopped it from starting. The instance isn't
     * needed, and nothing else changes.
     *
     * @param serverId the server's folder name
     * @param mods     the mods, all of them the server's
     * @return one line for the log, or a readable error; never throws
     */
    public OperationResult<String> leaveOutMods(final String serverId, final List<ModReference> mods) {
        packBuildService.deleteUnusedZips();
        return loadBuiltServer(serverId).flatMap(server -> buildService
                .changeMods(server.getPackDefinition().serverFiles(), Set.copyOf(mods), List.of(), Path.of(""))
                .flatMap(serverFiles -> storeSides(server, mods, ModSide.CLIENT, serverFiles))
                .map(ignoredSave -> "Left out of the server: " + joinNames(mods) + "."));
    }

    /**
     * Puts mods that were left out on the server after all, because others need them.
     *
     * @param serverId the server's folder name
     * @param mods     the mods, all of them left out before
     * @return one line for the log, or a readable error when the instance no longer has one;
     *         never throws
     */
    public OperationResult<String> putBackMods(final String serverId, final List<ModReference> mods) {
        packBuildService.deleteUnusedZips();
        return loadBuiltServer(serverId).flatMap(server -> readInstance(server).flatMap(instance -> {
            final List<InstalledMod> installedMods = instance.installedMods().stream()
                    .filter(candidate -> mods.contains(candidate.reference()))
                    .toList();
            if (installedMods.size() < mods.size()) {
                return OperationResult.failure(new UserFacingError(
                        "Your instance has changed",
                        "It no longer has " + joinNames(mods) + " in the version this server was built with.",
                        "",
                        ServerFiles.REBUILD_HINT));
            }
            return buildService.changeMods(server.getPackDefinition().serverFiles(), Set.of(),
                            installedMods, instance.directory().resolve(MODS_FOLDER))
                    .flatMap(serverFiles -> storeSides(server, mods, ModSide.BOTH, serverFiles))
                    .map(ignoredSave -> "Put on the server: " + joinNames(mods) + ".");
        }));
    }

    /**
     * @param serverId the server's folder name
     * @return the mods left out of it with their jars, as far as its instance still has them
     */
    public Map<ModReference, Path> findLeftOutJars(final String serverId) {
        final OperationResult<Map<ModReference, Path>> jarsResult =
                loadBuiltServer(serverId).flatMap(server -> readInstance(server).map(instance -> {
            final Map<ModReference, Path> leftOutJars = new LinkedHashMap<>();
            instance.installedMods().stream()
                    .filter(mod -> server.pack().orElseThrow().leftOutMods().contains(mod.reference()))
                    .forEach(mod -> leftOutJars.put(
                            mod.reference(), instance.directory().resolve(MODS_FOLDER).resolve(mod.fileName())));
            return leftOutJars;
        }));
        return jarsResult.isSuccess() ? jarsResult.getValue() : Map.of();
    }

    private OperationResult<Void> storeSides(
            final ServerProfile server,
            final List<ModReference> mods,
            final ModSide side,
            final ServerFiles serverFiles) {
        final Map<Integer, ModSide> newSides = mods.stream()
                .collect(Collectors.toMap(ModReference::projectId, mod -> side, (first, second) -> first));
        return modClassificationService.saveOwnerSides(newSides).flatMap(ignoredSave -> storePack(
                server, server.pack().orElseThrow().withConfirmedSides(newSides).withServerFiles(serverFiles)));
    }

    private static String joinNames(final List<ModReference> mods) {
        return mods.stream().map(ModReference::displayName).collect(Collectors.joining(", "));
    }

    private OperationResult<Void> storePack(final ServerProfile server, final ResolvedPack pack) {
        return profileStore.saveProfile(server.withPack(pack));
    }

    private OperationResult<ServerProfile> loadBuiltServer(final String serverId) {
        return profileStore.loadProfileById(serverId).flatMap(server ->
                server.pack().filter(pack -> pack.definition().serverFiles().isBuiltHere()).isPresent()
                        ? OperationResult.success(server)
                        : OperationResult.failure(new UserFacingError(
                                "Nothing to rebuild",
                                server.name() + " runs the server files its pack's author publishes.",
                                "",
                                "")));
    }

    private static OperationResult<InstanceInfo> readInstance(final ServerProfile server) {
        return server.settings().instanceDirectory()
                .map(instanceDirectory -> new InstanceReaderService(instanceDirectory).readInstance())
                .orElseGet(() -> OperationResult.failure(new UserFacingError(
                        "No CurseForge instance", server.name() + " isn't linked to an instance.", "", "")));
    }

    /** A world made on one Minecraft version or pack can break on another. */
    private OperationResult<InstanceInfo> readMatchingInstance(final ServerProfile server) {
        final PackDefinition definition = server.getPackDefinition();
        return readInstance(server).flatMap(instance -> instance.packProjectId() == definition.packProjectId()
                && instance.packFileId() == definition.packFileId()
                && instance.serverFilesFileId().isEmpty()
                && instance.minecraftVersion().equals(definition.minecraftVersion())
                && instance.modLoader() == definition.modLoader()
                ? OperationResult.success(instance)
                : OperationResult.failure(new UserFacingError(
                        "Your instance holds another pack now",
                        "This server stays on " + definition.getDisplayName() + " for Minecraft "
                                + definition.minecraftVersion() + ". Your instance has " + instance.packName() + " "
                                + instance.packVersion() + " for Minecraft " + instance.minecraftVersion() + ".",
                        instance.directory().toString(),
                        "Add another server for it; this one keeps running as it is.")));
    }
}
