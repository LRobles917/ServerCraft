package io.github.lrobles917.servercraft.server;

import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;

/**
 * Swaps the server that runs for another one (#42): stop, which saves the world, then
 * switch. Whatever can go wrong with the wanted server is checked before the stop, and a
 * stop that fails switches nothing. Starting is the caller's next step.
 */
public final class ServerSwapService implements Service {

    private final ProfileStoreService profileStore;
    private final ProfilePackService profilePackService;
    private final ProfileSwitchService profileSwitchService;
    private final ContainerCommandService containerCommands;

    /**
     * @param profileStore         the saved servers
     * @param profilePackService   gives a server saved before #41 its stored pack
     * @param profileSwitchService makes the wanted server the active one
     * @param containerCommands    stops the running one and says who is online
     */
    public ServerSwapService(
            final ProfileStoreService profileStore,
            final ProfilePackService profilePackService,
            final ProfileSwitchService profileSwitchService,
            final ContainerCommandService containerCommands) {
        this.profileStore = Objects.requireNonNull(profileStore, "profileStore");
        this.profilePackService = Objects.requireNonNull(profilePackService, "profilePackService");
        this.profileSwitchService = Objects.requireNonNull(profileSwitchService, "profileSwitchService");
        this.containerCommands = Objects.requireNonNull(containerCommands, "containerCommands");
    }

    /**
     * @param wantedId the server to switch to, by folder name
     * @return what to ask first, or a readable error when it can't be switched to
     */
    public OperationResult<SwapQuestion> prepareSwap(final String wantedId) {
        final OperationResult<ServerProfile> wantedResult = loadStartableServer(wantedId);
        if (wantedResult.isFailure()) {
            return OperationResult.failure(wantedResult.getError());
        }
        return containerCommands.isContainerRunning().flatMap(isRunning ->
                readCurrentName().map(currentName -> new SwapQuestion(
                        wantedId, wantedResult.getValue().name(), currentName, isRunning,
                        isRunning ? readPlayersLine() : "")));
    }

    /**
     * Stops the active server when it runs, then switches.
     *
     * @param wantedId the server to switch to, by folder name
     * @return the server that is active now, or a readable error with the old one still
     *         active
     */
    public OperationResult<ServerProfile> swapTo(final String wantedId) {
        return loadStartableServer(wantedId).flatMap(wantedServer -> containerCommands.isContainerRunning()
                .flatMap(isRunning -> isRunning
                        ? containerCommands.stopServer()
                        : OperationResult.<Void>success(null))
                .flatMap(ignoredStop -> profileSwitchService.switchTo(wantedServer)));
    }

    private OperationResult<ServerProfile> loadStartableServer(final String wantedId) {
        return profileStore.loadProfileById(wantedId).flatMap(profilePackService::ensurePack);
    }

    private OperationResult<String> readCurrentName() {
        final OperationResult<ServerProfile> activeResult = profileStore.loadActiveProfile();
        // Switching is the way out of an active server whose file is broken.
        return activeResult.isSuccess()
                ? OperationResult.success(activeResult.getValue().name())
                : profileStore.readActiveProfileId();
    }

    private String readPlayersLine() {
        final OperationResult<String> playersResult = containerCommands.sendConsoleCommand("list");
        return playersResult.isSuccess() ? playersResult.getValue().trim() : "";
    }
}
