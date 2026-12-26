package io.github.lrobles917.servercraft.server;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Supplier;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;

/**
 * Copies a saved server, with or without its world (#42). It is also the safety copy before
 * a server's files are rebuilt (#43).
 */
public final class ServerDuplicationService implements Service {

    private final ProfileStoreService profileStore;
    private final ProfilePackService profilePackService;
    private final WorldFolderService worldFolderService;
    private final Supplier<OperationResult<Boolean>> runningCheck;

    /**
     * @param profileStore       the saved servers
     * @param profilePackService gives a server saved before #41 its stored pack
     * @param worldFolderService copies the world folder
     * @param runningCheck       whether a server runs now
     */
    public ServerDuplicationService(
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
}
