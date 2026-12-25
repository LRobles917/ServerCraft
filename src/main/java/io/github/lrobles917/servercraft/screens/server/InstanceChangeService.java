package io.github.lrobles917.servercraft.screens.server;

import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReview;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.profile.InstanceChange;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;

/**
 * Tells the server screen when the active server's CurseForge instance has changed, and
 * puts its mod changes on the server when the owner asks (#41).
 */
public final class InstanceChangeService implements Service {

    private final ProfileStoreService profileStore;
    private final ModClassificationService modClassificationService;
    private final PackResolutionService packResolutionService;
    private final ProfilePackService profilePackService;

    /**
     * What the notice shows.
     *
     * @param profileId the server it is about, so applying never changes another one
     * @param change    what differs
     * @param message   the same, in a sentence or two
     */
    public record Notice(String profileId, InstanceChange change, String message) {

        public Notice {
            Objects.requireNonNull(profileId, "profileId");
            Objects.requireNonNull(change, "change");
            Objects.requireNonNull(message, "message");
        }
    }

    /**
     * @param profileStore    the saved servers
     * @param configDirectory ServerCraft's config folder, where the owner's answers about
     *                        added mods are kept
     */
    public InstanceChangeService(final ProfileStoreService profileStore, final Path configDirectory) {
        this.profileStore = Objects.requireNonNull(profileStore, "profileStore");
        this.modClassificationService = ModClassificationService.createForConfigDirectory(configDirectory);
        this.packResolutionService = new PackResolutionService(modClassificationService);
        this.profilePackService = new ProfilePackService(profileStore, packResolutionService);
    }

    /**
     * @return what changed in the active server's instance, empty when nothing did; or a
     *         readable error; never throws
     */
    public OperationResult<Optional<Notice>> findNotice() {
        return profileStore.loadActiveProfile().map(profile -> profilePackService.findInstanceChange(profile)
                .map(change -> new Notice(profile.id(), change, change.describe(profile.pack().orElseThrow()))));
    }

    /**
     * @param sidesByProjectId the owner's answers about added mods
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> saveModSides(final Map<Integer, ModSide> sidesByProjectId) {
        return modClassificationService.saveOwnerSides(sidesByProjectId);
    }

    /**
     * @param notice a notice with added mods ServerCraft doesn't know
     * @return those mods with a suggestion each, or a readable error; never throws
     */
    public OperationResult<ModReview> createModReview(final Notice notice) {
        return profileStore.loadProfileById(notice.profileId()).flatMap(profile ->
                packResolutionService.createModReview(profile.settings().instanceDirectory().orElseThrow()));
    }

    /**
     * Stores the instance's added mods with the server.
     *
     * @param notice what the owner agreed to
     * @return one line for the log, or a readable error; never throws
     */
    public OperationResult<String> applyChange(final Notice notice) {
        Objects.requireNonNull(notice, "notice");
        return profileStore.loadProfileById(notice.profileId())
                .flatMap(profilePackService::applyInstanceChange)
                .map(ignoredProfile -> "The server's added mods now match your CurseForge instance. "
                        + "They are put in place the next time you press Start.");
    }
}
