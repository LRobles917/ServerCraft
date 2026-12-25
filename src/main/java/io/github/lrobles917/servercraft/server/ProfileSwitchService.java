package io.github.lrobles917.servercraft.server;

import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.Supplier;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;

/**
 * Makes another saved server the active one (#39): compose.yaml becomes that server's,
 * then {@code host.json} names it. The servers share the ports, the tunnel and the
 * containers' names, so this refuses while one runs, and also when it can't tell.
 */
public final class ProfileSwitchService implements Service {

    private final ProfileStoreService profileStore;
    private final Supplier<OperationResult<Boolean>> runningCheck;
    private final ComposeWriterService composeWriterService;
    private final MemoryAllocationService memoryService;
    private final ProfilePackService profilePackService;
    private final Map<String, String> environment;

    /**
     * @param profileStore          the saved servers
     * @param runningCheck          whether a server runs now, normally
     *                              {@code ContainerCommandService::isContainerRunning}
     * @param composeWriterService  writes the compose file (per-OS mount options)
     * @param memoryService         the RAM rules
     * @param profilePackService    gives a server saved before #41 its stored pack
     * @param environment           the process environment, for {@code SERVERCRAFT_MEMORY}
     */
    public ProfileSwitchService(
            final ProfileStoreService profileStore,
            final Supplier<OperationResult<Boolean>> runningCheck,
            final ComposeWriterService composeWriterService,
            final MemoryAllocationService memoryService,
            final ProfilePackService profilePackService,
            final Map<String, String> environment) {
        this.profileStore = Objects.requireNonNull(profileStore, "profileStore");
        this.runningCheck = Objects.requireNonNull(runningCheck, "runningCheck");
        this.composeWriterService = Objects.requireNonNull(composeWriterService, "composeWriterService");
        this.memoryService = Objects.requireNonNull(memoryService, "memoryService");
        this.profilePackService = Objects.requireNonNull(profilePackService, "profilePackService");
        this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
    }

    /**
     * @param nameOrId the server to make active, by name or folder name; naming the one that
     *                 already is changes nothing, whether it runs or not
     * @return the active server, or a readable error with the old one still active; never
     *         throws
     */
    public OperationResult<ServerProfile> switchToProfile(final String nameOrId) {
        return profileStore.findProfile(nameOrId).flatMap(this::switchTo);
    }

    /**
     * @param wantedProfile the server to make active
     * @return the active server, or a readable error with the old one still active; never
     *         throws
     */
    public OperationResult<ServerProfile> switchTo(final ServerProfile wantedProfile) {
        Objects.requireNonNull(wantedProfile, "wantedProfile");
        // Only the ID: the way out of an active server whose file is broken is to switch.
        final OperationResult<String> activeIdResult = profileStore.readActiveProfileId();
        if (activeIdResult.isFailure()) {
            return OperationResult.failure(activeIdResult.getError());
        }
        if (wantedProfile.id().equals(activeIdResult.getValue())) {
            return OperationResult.success(wantedProfile);
        }
        final OperationResult<Boolean> runningResult = runningCheck.get();
        if (runningResult.isFailure()) {
            return OperationResult.failure(runningResult.getError());
        }
        if (runningResult.getValue()) {
            return OperationResult.failure(new UserFacingError(
                    "A server is running",
                    "Only one server runs at a time, and one is running now.",
                    "",
                    "Stop it first; that saves its world. Then switch to " + wantedProfile.name() + "."));
        }
        final OperationResult<ServerProfile> previousResult = profileStore.loadActiveProfile();
        final OperationResult<MemoryAllocation> prepareResult = prepareComposeFile(wantedProfile);
        if (prepareResult.isFailure()) {
            return OperationResult.failure(prepareResult.getError());
        }
        final OperationResult<Void> saveResult = profileStore.saveActiveProfile(wantedProfile);
        if (saveResult.isFailure()) {
            if (previousResult.isSuccess()) {
                // Every Start writes compose.yaml again, so this only keeps the two in step until then.
                prepareComposeFile(previousResult.getValue());
            }
            return OperationResult.failure(saveResult.getError());
        }
        return OperationResult.success(wantedProfile);
    }

    private OperationResult<MemoryAllocation> prepareComposeFile(final ServerProfile profile) {
        return profilePackService.ensurePack(profile).flatMap(readyProfile -> new StartPreparationService(
                profileStore.getHostPaths(readyProfile), composeWriterService, memoryService, environment)
                .prepareComposeFile(
                        readyProfile.settings(), readyProfile.pack().orElseThrow(), OptionalInt.empty()));
    }
}
