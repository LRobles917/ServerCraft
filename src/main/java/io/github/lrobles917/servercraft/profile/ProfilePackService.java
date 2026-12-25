package io.github.lrobles917.servercraft.profile;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.instance.InstalledMod;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.InstanceReaderService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;

/**
 * Keeps a server on the pack that was chosen for it (#41). The pack is stored with the
 * server, so a CurseForge update, or a deleted instance, never changes what Start starts.
 * This service says when the instance has moved on, and applies added mods when asked.
 */
public final class ProfilePackService implements Service {

    private final ProfileStoreService profileStore;
    private final PackResolutionService packResolutionService;

    /**
     * @param profileStore          the saved servers
     * @param packResolutionService works out a pack from its instance
     */
    public ProfilePackService(
            final ProfileStoreService profileStore, final PackResolutionService packResolutionService) {
        this.profileStore = Objects.requireNonNull(profileStore, "profileStore");
        this.packResolutionService = Objects.requireNonNull(packResolutionService, "packResolutionService");
    }

    /**
     * Gives a server saved before #41 its stored pack: the one it would have started with.
     *
     * @param profile a saved server
     * @return the same server with a pack, or a readable error when its instance can't be
     *         used or has mods nobody has sorted; never throws
     */
    public OperationResult<ServerProfile> ensurePack(final ServerProfile profile) {
        Objects.requireNonNull(profile, "profile");
        if (profile.pack().isPresent()) {
            return OperationResult.success(profile);
        }
        return packResolutionService.resolvePack(profile.settings().instanceDirectory())
                .flatMap(ProfilePackService::requireSortedMods)
                .flatMap(ProfilePackService::requireServerFiles)
                .flatMap(pack -> storePack(profile, pack));
    }

    /**
     * Compares a server with its CurseForge instance. An instance that is gone or can't be
     * read is no change: the server doesn't need it.
     *
     * @param profile a saved server
     * @return the difference, or empty when there is none; never throws
     */
    public Optional<InstanceChange> findInstanceChange(final ServerProfile profile) {
        Objects.requireNonNull(profile, "profile");
        if (profile.pack().isEmpty() || profile.settings().instanceDirectory().filter(Files::isDirectory).isEmpty()) {
            return Optional.empty();
        }
        final ResolvedPack storedPack = profile.pack().get();
        final PackDefinition storedDefinition = storedPack.definition();
        final OperationResult<InstanceInfo> instanceResult =
                new InstanceReaderService(profile.settings().instanceDirectory().get()).readInstance();
        if (instanceResult.isFailure()) {
            return Optional.empty();
        }
        final InstanceInfo instance = instanceResult.getValue();
        if (storedDefinition.serverFiles().isBuiltHere()) {
            return findChangeForBuiltFiles(storedPack, instance);
        }
        if (instance.packProjectId() != storedDefinition.packProjectId()
                || instance.packFileId() != storedDefinition.packFileId()) {
            return Optional.of(createOtherPackChange((instance.packName() + " " + instance.packVersion()).trim()));
        }
        final OperationResult<ResolvedPack> currentResult =
                packResolutionService.resolveInstance(instance, storedDefinition.javaVersion());
        if (currentResult.isFailure()) {
            return Optional.empty();
        }
        final ResolvedPack currentPack = currentResult.getValue();
        final Map<Integer, ModReference> storedMods = indexByProject(storedPack.serverMods());
        final Map<Integer, ModReference> currentMods = indexByProject(currentPack.serverMods());
        final InstanceChange change = new InstanceChange(
                Optional.empty(),
                currentPack.unknownMods(),
                currentPack.serverMods().stream()
                        .filter(mod -> !storedMods.containsKey(mod.projectId()))
                        .toList(),
                currentPack.serverMods().stream()
                        .filter(mod -> storedMods.containsKey(mod.projectId())
                                && storedMods.get(mod.projectId()).fileId() != mod.fileId())
                        .toList(),
                storedPack.serverMods().stream()
                        .filter(mod -> !currentMods.containsKey(mod.projectId()))
                        .toList(),
                // Only the mods change: the rest stays exactly as it was chosen.
                Optional.of(new ResolvedPack(storedDefinition, currentPack.serverMods(), currentPack.unknownMods())),
                false);
        return change.unsortedMods().isEmpty() && change.addedMods().isEmpty()
                && change.updatedMods().isEmpty() && change.removedMods().isEmpty()
                ? Optional.empty()
                : Optional.of(change);
    }

    private static InstanceChange createOtherPackChange(final String otherPackName) {
        return new InstanceChange(
                Optional.of(otherPackName), List.of(), List.of(), List.of(), List.of(), Optional.empty(), false);
    }

    /**
     * Compares only the IDs: opening every jar to sort it again waits until the owner asks
     * for a rebuild (#43).
     */
    private static Optional<InstanceChange> findChangeForBuiltFiles(
            final ResolvedPack storedPack, final InstanceInfo instance) {
        final PackDefinition storedDefinition = storedPack.definition();
        if (instance.packProjectId() != storedDefinition.packProjectId()
                || instance.packFileId() != storedDefinition.packFileId()) {
            return Optional.of(createOtherPackChange((instance.packName() + " " + instance.packVersion()).trim()));
        }
        if (!instance.minecraftVersion().equals(storedDefinition.minecraftVersion())
                || instance.modLoader() != storedDefinition.modLoader()) {
            return Optional.of(createOtherPackChange(instance.packName() + " on Minecraft "
                    + instance.minecraftVersion() + " with " + instance.modLoader().getDisplayName()));
        }
        final Map<Integer, ModReference> serverMods = indexByProject(storedPack.serverMods());
        final Map<Integer, ModReference> leftOutMods = indexByProject(storedPack.leftOutMods());
        final List<ModReference> installedMods =
                instance.installedMods().stream().map(InstalledMod::reference).toList();
        final Map<Integer, ModReference> installedById = indexByProject(installedMods);
        final InstanceChange change = new InstanceChange(
                Optional.empty(),
                installedMods.stream()
                        .filter(mod -> !serverMods.containsKey(mod.projectId())
                                && !leftOutMods.containsKey(mod.projectId()))
                        .toList(),
                List.of(),
                installedMods.stream()
                        .filter(mod -> serverMods.containsKey(mod.projectId())
                                && serverMods.get(mod.projectId()).fileId() != mod.fileId())
                        .toList(),
                storedPack.serverMods().stream()
                        .filter(mod -> !installedById.containsKey(mod.projectId()))
                        .toList(),
                Optional.empty(),
                true);
        return change.unsortedMods().isEmpty() && change.updatedMods().isEmpty() && change.removedMods().isEmpty()
                ? Optional.empty()
                : Optional.of(change);
    }

    /**
     * Stores the instance's added mods with the server; the next Start installs them.
     *
     * @param profile a saved server
     * @return the server with its new mods, the same one when nothing differs, or a readable
     *         error when a mod isn't sorted yet or the pack itself is another one
     */
    public OperationResult<ServerProfile> applyInstanceChange(final ServerProfile profile) {
        final Optional<InstanceChange> change = findInstanceChange(profile);
        if (change.isEmpty()) {
            return OperationResult.success(profile);
        }
        return change.get().changedPack()
                .map(changedPack -> requireSortedMods(changedPack).flatMap(pack -> storePack(profile, pack)))
                .orElseGet(() -> OperationResult.failure(new UserFacingError(
                        "The pack itself changed",
                        change.get().describe(profile.pack().orElseThrow()),
                        "",
                        "ServerCraft can't update a server to another pack version yet.")));
    }

    private OperationResult<ServerProfile> storePack(final ServerProfile profile, final ResolvedPack pack) {
        final ServerProfile updatedProfile = profile.withPack(pack);
        // Before setup there is nothing to store it with.
        return profileStore.isConfigured()
                ? profileStore.saveProfile(updatedProfile).map(ignoredSave -> updatedProfile)
                : OperationResult.success(updatedProfile);
    }

    private static OperationResult<ResolvedPack> requireServerFiles(final ResolvedPack pack) {
        return pack.definition().serverFiles().isUnbuilt()
                ? OperationResult.failure(new UserFacingError(
                        "This server has no server files yet",
                        "The author of " + pack.definition().packName() + " publishes none,"
                                + " so ServerCraft builds them.",
                        "",
                        "Open Settings in ServerCraft and save once; it shows you the list of mods first."))
                : OperationResult.success(pack);
    }

    private static OperationResult<ResolvedPack> requireSortedMods(final ResolvedPack pack) {
        return pack.unknownMods().isEmpty()
                ? OperationResult.success(pack)
                : OperationResult.failure(PackResolutionService.createUnknownModsError(pack.unknownMods()));
    }

    private static Map<Integer, ModReference> indexByProject(final List<ModReference> mods) {
        return mods.stream().collect(Collectors.toMap(
                ModReference::projectId, Function.identity(), (firstMod, ignoredRepeat) -> firstMod));
    }
}
