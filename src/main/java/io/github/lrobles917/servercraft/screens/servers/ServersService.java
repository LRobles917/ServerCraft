package io.github.lrobles917.servercraft.screens.servers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.profile.ProfileEntry;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.server.WorldFolderInfo;
import io.github.lrobles917.servercraft.server.WorldFolderService;

/**
 * What the servers screen does with the saved servers (#42): list, measure, rename,
 * duplicate and delete them. Switching is the server screen's job.
 */
public final class ServersService implements Service {

    private final ProfileStoreService profileStore;
    private final ProfilePackService profilePackService;
    private final WorldFolderService worldFolderService;
    private final Supplier<OperationResult<Boolean>> runningCheck;

    /**
     * @param profileStore       the saved servers
     * @param profilePackService gives a server saved before #41 its stored pack
     * @param worldFolderService measures, copies and deletes their folders
     * @param runningCheck       whether a server runs now
     */
    public ServersService(
            final ProfileStoreService profileStore,
            final ProfilePackService profilePackService,
            final WorldFolderService worldFolderService,
            final Supplier<OperationResult<Boolean>> runningCheck) {
        this.profileStore = Objects.requireNonNull(profileStore, "profileStore");
        this.profilePackService = Objects.requireNonNull(profilePackService, "profilePackService");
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
            return new ServerSummary(entry.id(), entry.id(), entry.isActive(), isRunning, "", "",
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
                : formatSize(folderInfo.sizeBytes()) + " on disk" + folderInfo.lastRunAt()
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
                : Optional.of(formatSize(folderInfo.sizeBytes())));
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
        return profileStore.loadProfileById(id)
                .flatMap(profilePackService::ensurePack)
                .flatMap(source -> profileStore
                        .prepareProfile(newName, source.settings(), source.pack().orElseThrow())
                        .flatMap(copy -> (includesWorld ? copyWorld(source, copy) : OperationResult.<Void>success(null))
                                // Only now is it a server: an interrupted copy never shows up in the list.
                                .flatMap(ignoredCopy -> profileStore.addProfile(copy))
                                .map(ignoredSave -> copy.name())));
    }

    private OperationResult<Void> copyWorld(final ServerProfile source, final ServerProfile copy) {
        final Path sourceDirectory = profileStore.getHostPaths(source).serverWorldDirectory();
        if (!Files.isDirectory(sourceDirectory)) {
            return OperationResult.success(null);
        }
        return requireStopped(source.id()).flatMap(ignoredCheck -> worldFolderService.copyFolder(
                sourceDirectory, profileStore.getHostPaths(copy).serverWorldDirectory()));
    }

    /** A world that is being written would be copied half old and half new. */
    private OperationResult<Void> requireStopped(final String id) {
        return profileStore.readActiveProfileId().flatMap(activeId -> activeId.equals(id)
                ? runningCheck.get().flatMap(isRunning -> isRunning
                        ? OperationResult.failure(new UserFacingError(
                                "The server is running",
                                "Its world can only be copied while it is stopped.",
                                "",
                                "Stop it first, or duplicate it without its world."))
                        : OperationResult.success(null))
                : OperationResult.success(null));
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
                .flatMap(ignoredDelete -> profileStore.deleteProfile(id));
    }

    /**
     * @param sizeBytes a number of bytes
     * @return it in decimal units, like the rest of the app, e.g. "2.3 GB" or "297 MB"
     */
    static String formatSize(final long sizeBytes) {
        return sizeBytes >= 1_000_000_000L
                ? String.format(Locale.ROOT, "%.1f GB", sizeBytes / 1_000_000_000.0)
                : Math.max(1, Math.round(sizeBytes / 1_000_000.0)) + " MB";
    }
}
