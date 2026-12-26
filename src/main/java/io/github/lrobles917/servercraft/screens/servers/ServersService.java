package io.github.lrobles917.servercraft.screens.servers;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.SizeText;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.profile.ProfileEntry;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.server.ServerDuplicationService;
import io.github.lrobles917.servercraft.server.WorldFolderInfo;
import io.github.lrobles917.servercraft.server.WorldFolderService;
import io.github.lrobles917.servercraft.serverfiles.PackBuildService;

/**
 * What the servers screen does with the saved servers (#42): list, measure, rename,
 * duplicate and delete them. Switching is the server screen's job.
 */
public final class ServersService implements Service {

    private final ProfileStoreService profileStore;
    private final ServerDuplicationService duplicationService;
    private final PackBuildService packBuildService;
    private final WorldFolderService worldFolderService;
    private final Supplier<OperationResult<Boolean>> runningCheck;

    /**
     * @param profileStore       the saved servers
     * @param duplicationService copies a server
     * @param packBuildService   cleans up the server files only a deleted server used
     * @param worldFolderService measures and deletes their folders
     * @param runningCheck       whether a server runs now
     */
    public ServersService(
            final ProfileStoreService profileStore,
            final ServerDuplicationService duplicationService,
            final PackBuildService packBuildService,
            final WorldFolderService worldFolderService,
            final Supplier<OperationResult<Boolean>> runningCheck) {
        this.profileStore = Objects.requireNonNull(profileStore, "profileStore");
        this.duplicationService = Objects.requireNonNull(duplicationService, "duplicationService");
        this.packBuildService = Objects.requireNonNull(packBuildService, "packBuildService");
        this.worldFolderService = Objects.requireNonNull(worldFolderService, "worldFolderService");
        this.runningCheck = Objects.requireNonNull(runningCheck, "runningCheck");
    }

    /**
     * @return every saved server by name; or a readable error; never throws
     */
    public OperationResult<List<ServerSummary>> listServers() {
        final OperationResult<Boolean> runningResult = runningCheck.get();
        // With no container engine nothing runs, and the list is still worth showing.
        final boolean isServerRunning = runningResult.isSuccess() && runningResult.getValue();
        return profileStore.listProfiles().map(entries -> entries.stream()
                .map(entry -> createSummary(entry, entry.isActive() && isServerRunning))
                .toList());
    }

    private static ServerSummary createSummary(final ProfileEntry entry, final boolean isRunning) {
        if (entry.profileResult().isFailure()) {
            final UserFacingError error = entry.profileResult().getError();
            return new ServerSummary(entry.id(), entry.id(), entry.isActive(), isRunning, "", "", false,
                    Optional.of((error.getErrorMessage() + " " + error.getSuggestedAction()).trim()));
        }
        final ServerProfile server = entry.profileResult().getValue();
        final PackDefinition pack = server.getPackDefinition();
        return new ServerSummary(
                server.id(), server.name(), entry.isActive(), isRunning,
                pack.getDisplayName() + " \u00b7 Minecraft " + pack.minecraftVersion()
                        + " \u00b7 " + pack.modLoader().getDisplayName(),
                server.settings().memoryGigabytes()
                        .map(gigabytes -> gigabytes + " GB of RAM")
                        .orElse("RAM chosen at each start"),
                pack.serverFiles().isBuiltHere(),
                Optional.empty());
    }

    /**
     * Adds up a server's files, which takes a moment for a big world.
     *
     * @param id the server's folder name
     * @return its size and when it last ran, e.g. "2.3 GB on disk \u00b7 last ran Dec 24, 2026"; or
     *         a readable error
     */
    public OperationResult<String> describeFiles(final String id) {
        return measureServer(id).map(folderInfo -> folderInfo.sizeBytes() == 0
                ? "no world yet"
                : SizeText.format(folderInfo.sizeBytes()) + " on disk" + folderInfo.lastRunAt()
                        .map(lastRunAt -> " \u00b7 last ran " + DateTimeFormatter
                                .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                                .withZone(ZoneId.systemDefault())
                                .format(lastRunAt))
                        .orElse(" \u00b7 never ran"));
    }

    /**
     * @param id the server's folder name
     * @return how much deleting it frees, or copying it takes, e.g. "2.3 GB"; empty when it
     *         has no files; or a readable error
     */
    public OperationResult<Optional<String>> readSize(final String id) {
        return measureServer(id).map(folderInfo -> folderInfo.sizeBytes() == 0
                ? Optional.empty()
                : Optional.of(SizeText.format(folderInfo.sizeBytes())));
    }

    private OperationResult<WorldFolderInfo> measureServer(final String id) {
        return profileStore.loadProfileById(id).map(server ->
                worldFolderService.measureFolder(profileStore.getHostPaths(server).serverWorldDirectory()));
    }

    /**
     * @param id      the server's folder name
     * @param newName its new name
     * @return the name it has now, or a readable error; never throws
     */
    public OperationResult<String> renameServer(final String id, final String newName) {
        return profileStore.renameProfile(id, newName).map(ServerProfile::name);
    }

    /**
     * @param name a server's name
     * @return a free name for its copy
     */
    public String suggestCopyName(final String name) {
        return profileStore.suggestName(name);
    }

    /**
     * Adds a server with the same pack, settings and players.
     *
     * @param id            the server to copy, by folder name
     * @param newName       what the copy is called
     * @param includesWorld true to copy its files too, which a running server refuses
     * @return the copy's name, or a readable error with nothing added; never throws
     */
    public OperationResult<String> duplicateServer(
            final String id, final String newName, final boolean includesWorld) {
        return duplicationService.duplicateServer(id, newName, includesWorld);
    }

    /**
     * Deletes a server with its world. The active one is refused.
     *
     * @param id the server's folder name
     * @return success, or a readable error; a deletion that stopped halfway can be tried
     *         again; never throws
     */
    public OperationResult<Void> deleteServer(final String id) {
        return profileStore.requireInactive(id)
                .flatMap(ignoredCheck -> profileStore.loadProfileById(id))
                .flatMap(server -> worldFolderService.deleteFolder(profileStore.getServerFolder(server)))
                .flatMap(ignoredDelete -> profileStore.deleteProfile(id))
                .map(ignoredDelete -> {
                    packBuildService.deleteUnusedZips();
                    return null;
                });
    }
}
