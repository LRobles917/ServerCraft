package io.github.lrobles917.servercraft.screens.setup;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.compose.PlayitKeyFileService;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.instance.InstanceFinderService;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.InstanceReaderService;
import io.github.lrobles917.servercraft.pack.BuiltInPackSource;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModReview;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.runtime.ProcessCommandRunner;
import io.github.lrobles917.servercraft.serverfiles.PackBuild;
import io.github.lrobles917.servercraft.serverfiles.PackBuildService;
import io.github.lrobles917.servercraft.serverfiles.ServerFilesBuildService;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;

/**
 * Saves the setup screen's choices for one server ({@link SetupTarget}). The pack is worked out first, so a CurseForge
 * instance that can't be used changes nothing. A server keeps the pack stored with it for
 * as long as the same instance is chosen, and one that already has a world can't get
 * another pack (#41). Unknown added mods block the save: the screen shows a suggestion for
 * each and the owner confirms ({@link #findModsToReview}, {@link #saveModSides}). A pack
 * without the author's server files gets its own, from the same list (#43). Then come the
 * server's settings and pack, the {@code .env} once, the playit.gg key (#8), and the
 * generated compose.yaml with the RAM rules applied, when it is the active server. On success the server screen can
 * Start.
 */
public final class SetupService implements Service {

    /**
     * The CurseForge console page where a user creates their own API key.
     */
    public static final String CURSEFORGE_API_KEYS_URL = "https://console.curseforge.com/#/api-keys";

    /**
     * The playit.gg page where the owner adds an agent and copies its secret key.
     */
    public static final String PLAYIT_AGENTS_URL = "https://playit.gg/account/agents";

    private final AppPathsService appPaths;
    private final SetupTarget target;
    private final ProfileStoreService profileStore;
    private final EnvFileService envFileService;
    private final ComposeWriterService composeWriterService;
    private final ModClassificationService modClassificationService;
    private final PackResolutionService packResolutionService;
    private final PackBuildService packBuildService;
    private final MemoryAllocationService memoryService;
    private final PlayitKeyFileService playitKeyFileService;
    private final InstanceFinderService instanceFinderService;

    /**
     * @param appPaths              the per-OS paths the files are written into
     * @param addSelinuxMountLabel  true on Linux, where bind mounts need {@code :Z}
     * @param target                the server to set up
     */
    public SetupService(
            final AppPathsService appPaths, final boolean addSelinuxMountLabel, final SetupTarget target) {
        this(appPaths, addSelinuxMountLabel, target,
                InstanceFinderService.createFor(
                        System.getenv(), System.getProperty("os.name", ""), Path.of(System.getProperty("user.home"))),
                new ModClassificationService(Optional.of(findOwnerModSidesFile(appPaths))));
    }

    private SetupService(
            final AppPathsService appPaths,
            final boolean addSelinuxMountLabel,
            final SetupTarget target,
            final InstanceFinderService instanceFinderService,
            final ModClassificationService modClassificationService) {
        this(appPaths, addSelinuxMountLabel, target, instanceFinderService, modClassificationService,
                new PackResolutionService(modClassificationService));
    }

    /**
     * @param appPaths              the per-OS paths the files are written into
     * @param addSelinuxMountLabel  true on Linux, where bind mounts need {@code :Z}
     * @param target                the server to set up
     * @param instanceFinderService finds the CurseForge instances to choose from
     * @param modClassificationService says which side each added mod belongs on, and keeps
     *                                 the owner's answers
     * @param packResolutionService works out a pack from its instance, with the same answers
     */
    public SetupService(
            final AppPathsService appPaths,
            final boolean addSelinuxMountLabel,
            final SetupTarget target,
            final InstanceFinderService instanceFinderService,
            final ModClassificationService modClassificationService,
            final PackResolutionService packResolutionService) {
        this.target = Objects.requireNonNull(target, "target");
        this.instanceFinderService = Objects.requireNonNull(instanceFinderService, "instanceFinderService");
        this.appPaths = Objects.requireNonNull(appPaths, "appPaths");
        this.profileStore = new ProfileStoreService(appPaths);
        this.envFileService = new EnvFileService();
        this.composeWriterService = new ComposeWriterService(addSelinuxMountLabel);
        this.modClassificationService =
                Objects.requireNonNull(modClassificationService, "modClassificationService");
        this.packResolutionService = Objects.requireNonNull(packResolutionService, "packResolutionService");
        this.packBuildService = new PackBuildService(
                profileStore, modClassificationService, new ServerFilesBuildService(appPaths.getDataDirectory()));
        this.memoryService = MemoryAllocationService.createForThisComputer(new ProcessCommandRunner());
        this.playitKeyFileService = new PlayitKeyFileService();
    }

    /**
     * Saves without touching the server's name or the playit.gg key.
     *
     * @param settings         the setup screen's choices, validated on save
     * @param curseForgeApiKey the user's own key; blank means "the stored one stays"
     * @return a one-line confirmation for the window, or a readable error; never throws
     */
    public OperationResult<String> saveSetup(final ServerSettings settings, final String curseForgeApiKey) {
        return saveSetup("", settings, curseForgeApiKey, "", false);
    }

    /**
     * @return the server the setup screen edits: with the defaults before the first save,
     *         and for a new one with this PC's players, ports and tunnel addresses; or a
     *         readable error
     */
    public OperationResult<ServerProfile> loadServer() {
        return switch (target.kind()) {
            case FIRST_SERVER -> profileStore.loadActiveProfile();
            case EXISTING_SERVER -> profileStore.loadProfileById(target.serverId());
            case NEW_SERVER -> profileStore.loadActiveProfile().map(this::createDraftServer);
        };
    }

    /** A new server before it is saved: it has no folders yet, and no pack is stored. */
    private ServerProfile createDraftServer(final ServerProfile activeServer) {
        final PackDefinition builtInPack = BuiltInPackSource.getPackDefinition();
        return new ServerProfile("", suggestServerName(builtInPack), "",
                activeServer.settings().createSettingsForNewServer(
                        Optional.empty(),
                        ServerSettings.createDefaultMotd(builtInPack.packName()),
                        builtInPack.getOfferedWorldTypes().getFirst()),
                Optional.empty());
    }

    /**
     * @param pack the pack a new server would run
     * @return a name for it that no other server has
     */
    public String suggestServerName(final PackDefinition pack) {
        return profileStore.suggestName(pack.packName());
    }

    /**
     * @param server the server the setup screen edits
     * @return the pack it has now, as a line of the pack list
     */
    public PackChoice getCurrentPackChoice(final ServerProfile server) {
        final PackDefinition pack = server.getPackDefinition();
        return server.settings().instanceDirectory()
                .map(instanceDirectory -> new PackChoice(Optional.of(instanceDirectory),
                        server.pack().isPresent()
                                ? pack.getDisplayName()
                                : String.valueOf(instanceDirectory.getFileName())))
                .orElseGet(SetupService::createBuiltInPackChoice);
    }

    /**
     * Looks for the CurseForge instances on this PC, which reads a file of each.
     *
     * @return the packs to choose from: the built-in one, then the instances by name
     */
    public List<PackChoice> listPackChoices() {
        return Stream.concat(
                Stream.of(createBuiltInPackChoice()),
                instanceFinderService.findInstances().stream()
                        .map(instance -> new PackChoice(Optional.of(instance.directory()), instance.describe())))
                .toList();
    }

    private static PackChoice createBuiltInPackChoice() {
        final PackDefinition builtInPack = BuiltInPackSource.getPackDefinition();
        return new PackChoice(Optional.empty(),
                builtInPack.packName() + " " + builtInPack.packVersion() + " (built in)");
    }

    /**
     * @return true when a playit.gg key is stored, so the tunnel runs with the server;
     *         the key itself is never read back
     */
    public boolean isPlayitKeyStored() {
        return playitKeyFileService.isKeyStored(
                appPaths.getDataDirectory().resolve(PlayitKeyFileService.KEY_FILE_NAME));
    }

    /**
     * Saves a pack that has no mods to look over.
     *
     * @param chosenName       what the owner calls the server
     * @param chosenSettings   the setup screen's choices, validated on save
     * @param curseForgeApiKey the user's own key; blank means "the stored one stays"
     * @param playitSecretKey  a new playit.gg agent key; blank means "the stored one stays"
     * @param removePlayitKey  true to forget the stored playit.gg key
     * @return a one-line confirmation for the window, or a readable error; never throws
     */
    public OperationResult<String> saveSetup(
            final String chosenName,
            final ServerSettings chosenSettings,
            final String curseForgeApiKey,
            final String playitSecretKey,
            final boolean removePlayitKey) {
        return saveSetup(chosenName, chosenSettings, curseForgeApiKey, playitSecretKey, removePlayitKey, Map.of());
    }

    /**
     * @param chosenName       what the owner calls the server; blank keeps the name it has, or
     *                         names a new one after its pack
     * @param chosenSettings   the setup screen's choices, validated on save; a blank name in
     *                         the server list becomes one made from the pack's name
     * @param curseForgeApiKey the user's own key; blank means "the stored one stays"
     * @param playitSecretKey  a new playit.gg agent key; blank means "the stored one stays"
     * @param removePlayitKey  true to forget the stored playit.gg key, turning the tunnel off
     * @param confirmedSides   the side the owner confirmed for each mod in the review, by
     *                         project ID; server files are only built with all of them (#43)
     * @return a one-line confirmation for the window, or a readable error; never throws
     */
    public OperationResult<String> saveSetup(
            final String chosenName,
            final ServerSettings chosenSettings,
            final String curseForgeApiKey,
            final String playitSecretKey,
            final boolean removePlayitKey,
            final Map<Integer, ModSide> confirmedSides) {
        Objects.requireNonNull(confirmedSides, "confirmedSides");
        Objects.requireNonNull(chosenName, "chosenName");
        Objects.requireNonNull(chosenSettings, "chosenSettings");
        Objects.requireNonNull(curseForgeApiKey, "curseForgeApiKey");
        Objects.requireNonNull(playitSecretKey, "playitSecretKey");
        final OperationResult<Void> keyCheckResult = requireApiKey(curseForgeApiKey);
        if (keyCheckResult.isFailure()) {
            return OperationResult.failure(keyCheckResult.getError());
        }
        final OperationResult<ServerProfile> serverResult = loadServer();
        if (serverResult.isFailure()) {
            return OperationResult.failure(serverResult.getError());
        }
        final ServerProfile server = serverResult.getValue();
        final OperationResult<ResolvedPack> packResult = choosePack(server, chosenSettings.instanceDirectory());
        if (packResult.isFailure()) {
            return OperationResult.failure(new UserFacingError(
                    "Setup could not be saved",
                    packResult.getError().getErrorMessage(),
                    packResult.getError().getTechnicalDetail(),
                    packResult.getError().getSuggestedAction()));
        }
        final ResolvedPack chosenPack = packResult.getValue();
        if (!chosenPack.unknownMods().isEmpty()) {
            return OperationResult.failure(PackResolutionService.createUnknownModsError(chosenPack.unknownMods()));
        }
        // Checked before a build that can take a minute.
        final OperationResult<String> nameCheckResult = checkServerName(server, chosenName);
        if (nameCheckResult.isFailure()) {
            return OperationResult.failure(nameCheckResult.getError());
        }
        final boolean needsBuild = chosenPack.definition().serverFiles().isUnbuilt();
        final OperationResult<PackBuild> buildResult = needsBuild
                ? packBuildService.buildPack(
                        chosenSettings.instanceDirectory().orElseThrow(), chosenPack, confirmedSides)
                : OperationResult.success(new PackBuild(chosenPack, List.of()));
        if (buildResult.isFailure()) {
            return OperationResult.failure(buildResult.getError());
        }
        final ResolvedPack pack = buildResult.getValue().pack();
        final ServerSettings settings =
                applyPackDefaults(chosenSettings, server.getPackDefinition(), pack.definition());
        final OperationResult<ServerProfile> serverWriteResult = saveServer(server, chosenName, settings, pack);
        if (serverWriteResult.isFailure()) {
            return OperationResult.failure(serverWriteResult.getError());
        }
        final ServerProfile savedServer = serverWriteResult.getValue();
        final HostPaths hostPaths = profileStore.getHostPaths(savedServer);
        final OperationResult<Void> envWriteResult = storeApiKey(curseForgeApiKey);
        if (envWriteResult.isFailure()) {
            return OperationResult.failure(envWriteResult.getError());
        }
        final OperationResult<Void> playitKeyResult = removePlayitKey
                ? playitKeyFileService.deleteKey(hostPaths.getPlayitSecretKeyFile())
                : playitSecretKey.isBlank()
                        ? OperationResult.success(null)
                        : playitKeyFileService.writeKey(hostPaths.getPlayitSecretKeyFile(), playitSecretKey);
        if (playitKeyResult.isFailure()) {
            return OperationResult.failure(playitKeyResult.getError());
        }
        final boolean isTunnelOn = playitKeyFileService.isKeyStored(hostPaths.getPlayitSecretKeyFile());
        final OperationResult<MemoryAllocation> memoryResult = memoryService.resolveMemoryAllocation(
                settings.memoryGigabytes(), System.getenv(), OptionalInt.empty(),
                pack.definition().memoryGuidance());
        if (memoryResult.isFailure()) {
            return OperationResult.failure(memoryResult.getError());
        }
        final OperationResult<String> activeIdResult = profileStore.readActiveProfileId();
        if (activeIdResult.isFailure()) {
            return OperationResult.failure(activeIdResult.getError());
        }
        if (activeIdResult.getValue().equals(savedServer.id())) {
            // There is one compose.yaml, always the active server's.
            final OperationResult<Void> composeWriteResult = composeWriterService.writeComposeFile(
                    appPaths.getDataDirectory().resolve("compose.yaml"),
                    settings, pack, memoryResult.getValue(), hostPaths, isTunnelOn);
            if (composeWriteResult.isFailure()) {
                return OperationResult.failure(composeWriteResult.getError());
            }
        }
        // Mods on top of the author's files are a handful; a pack built here has hundreds.
        final List<String> serverModNames = pack.definition().serverFiles().isBuiltHere() ? List.of()
                : pack.serverMods().stream()
                .map(serverMod -> serverMod.displayName())
                .collect(Collectors.toList());
        return OperationResult.success(
                (target.kind() == SetupTarget.Kind.NEW_SERVER ? "Added " + savedServer.name() + ": " : "Saved: ")
                        + pack.definition().getDisplayName()
                        + (serverModNames.isEmpty() ? "" : " with " + String.join(", ", serverModNames))
                        + ", " + memoryResult.getValue().gigabytes() + " GB of RAM ("
                        + memoryResult.getValue().reason() + ")."
                        + (needsBuild ? " Server files built: " + buildResult.getValue().describe() : "")
                        + describeInternetAccess(settings, isTunnelOn));
    }

    private OperationResult<String> checkServerName(final ServerProfile server, final String chosenName) {
        return chosenName.isBlank() || target.kind() == SetupTarget.Kind.FIRST_SERVER
                ? OperationResult.success(chosenName)
                : profileStore.checkName(chosenName, target.kind() == SetupTarget.Kind.EXISTING_SERVER
                        ? Optional.of(server.id()) : Optional.empty());
    }

    private OperationResult<ServerProfile> saveServer(
            final ServerProfile server,
            final String chosenName,
            final ServerSettings settings,
            final ResolvedPack pack) {
        return switch (target.kind()) {
            case FIRST_SERVER -> profileStore.saveActiveServer(settings, pack)
                    .flatMap(ignoredSave -> profileStore.loadActiveProfile());
            case EXISTING_SERVER -> profileStore
                    .checkName(chosenName.isBlank() ? server.name() : chosenName, Optional.of(server.id()))
                    .flatMap(checkedName -> {
                        final ServerProfile changedServer =
                                server.withName(checkedName).withSettings(settings).withPack(pack);
                        return profileStore.saveProfile(changedServer).map(ignoredSave -> changedServer);
                    });
            case NEW_SERVER -> profileStore.createProfile(
                    chosenName.isBlank() ? suggestServerName(pack.definition()) : chosenName, settings, pack);
        };
    }

    /**
     * Lists the mods the owner has to look over before saving: added ones ServerCraft
     * doesn't know, or all of them when it builds the server files (#43).
     *
     * @param instanceDirectory the CurseForge instance the owner chose, or empty
     * @return the mods with a suggestion each, empty when there is nothing to ask; or a
     *         readable error; never throws
     */
    public OperationResult<ModReview> findModsToReview(final Optional<Path> instanceDirectory) {
        return loadServer()
                .flatMap(server -> choosePack(server, instanceDirectory))
                .flatMap(pack -> pack.unknownMods().isEmpty() && !pack.definition().serverFiles().isUnbuilt()
                        ? OperationResult.success(new ModReview(List.of(), false))
                        : packResolutionService.createModReview(instanceDirectory.orElseThrow()));
    }

    /**
     * Works out the pack a save would store.
     */
    private OperationResult<ResolvedPack> choosePack(
            final ServerProfile server, final Optional<Path> instanceDirectory) {
        if (server.pack().isPresent() && server.settings().instanceDirectory().equals(instanceDirectory)) {
            // Saving other settings never moves a server to what its instance holds today.
            return OperationResult.success(server.pack().get());
        }
        final OperationResult<ResolvedPack> packResult = packResolutionService.resolvePack(instanceDirectory);
        if (packResult.isFailure()) {
            return packResult;
        }
        final PackDefinition currentPack = server.getPackDefinition();
        final PackDefinition chosenPack = packResult.getValue().definition();
        final boolean isOtherPack = server.pack().isPresent()
                ? !chosenPack.canShareWorldWith(currentPack)
                : !chosenPack.isSamePackAs(currentPack);
        return isOtherPack && target.kind() != SetupTarget.Kind.NEW_SERVER
                && hasServerFiles(profileStore.getHostPaths(server).serverWorldDirectory())
                ? OperationResult.failure(new UserFacingError(
                        "This server already has a pack",
                        "Its world was made with " + currentPack.getDisplayName() + ", and "
                                + chosenPack.getDisplayName() + " could damage it.",
                        "",
                        "Choose the pack it had before, or add another server for this one."))
                : packResult;
    }

    private static boolean hasServerFiles(final Path worldDirectory) {
        if (!Files.isDirectory(worldDirectory)) {
            return false;
        }
        try (Stream<Path> children = Files.list(worldDirectory)) {
            return children.findAny().isPresent();
        } catch (final IOException | UncheckedIOException | SecurityException unreadableFolder) {
            // A folder that can't be looked into may hold a world.
            return true;
        }
    }

    private static ServerSettings applyPackDefaults(
            final ServerSettings settings, final PackDefinition previousPack, final PackDefinition chosenPack) {
        final ServerSettings namedSettings = settings.motd().isBlank()
                ? settings.withMotd(ServerSettings.createDefaultMotd(chosenPack.packName()))
                : settings;
        if (previousPack.isSamePackAs(chosenPack)) {
            return namedSettings;
        }
        return BuiltInPackSource.isBuiltInPack(chosenPack)
                ? namedSettings.withBuiltInPackDefaults()
                : namedSettings.withPackDefaults();
    }

    /**
     * Remembers the owner's answers about added mods.
     *
     * @param sidesByProjectId the chosen side for each numeric project ID
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> saveModSides(final Map<Integer, ModSide> sidesByProjectId) {
        return modClassificationService.saveOwnerSides(sidesByProjectId);
    }

    /**
     * @return the file the owner's answers about added mods are kept in
     */
    public Path getOwnerModSidesFile() {
        return findOwnerModSidesFile(appPaths);
    }

    private static Path findOwnerModSidesFile(final AppPathsService appPaths) {
        return appPaths.getConfigDirectory().resolve(ModClassificationService.OWNER_SIDES_FILE_NAME);
    }

    private static String describeInternetAccess(final ServerSettings settings, final boolean isTunnelOn) {
        if (!isTunnelOn) {
            return "";
        }
        return settings.tunnelAddresses().gameAddress()
                .map(gameAddress -> " Friends join at " + gameAddress + " once the server runs.")
                .orElse(" The playit.gg tunnel starts with the server; add the address friends type"
                        + " to show it on the server screen.");
    }

    /**
     * Checks the chosen pack before anything is saved, so the setup screen can say what it
     * found.
     *
     * @param instanceDirectory the CurseForge instance the owner chose, or empty for the
     *                          built-in pack
     * @return what a save would store, or a readable error (not an instance, no server
     *         files, another pack than the server's world); never throws
     */
    public OperationResult<PackCheck> checkPack(final Optional<Path> instanceDirectory) {
        Objects.requireNonNull(instanceDirectory, "instanceDirectory");
        final OperationResult<ServerProfile> serverResult = loadServer();
        if (serverResult.isFailure()) {
            return OperationResult.failure(serverResult.getError());
        }
        final ServerProfile server = serverResult.getValue();
        final OperationResult<ResolvedPack> packResult = choosePack(server, instanceDirectory);
        if (packResult.isFailure()) {
            return OperationResult.failure(packResult.getError());
        }
        final ResolvedPack pack = packResult.getValue();
        final boolean isStoredPack = server.pack().filter(pack::equals).isPresent();
        final String summary = instanceDirectory.isEmpty() || isStoredPack
                ? describeStoredPack(pack)
                : new InstanceReaderService(instanceDirectory.get()).readInstance()
                        .map(instance -> describeInstance(instance, pack))
                        .getValue();
        return OperationResult.success(new PackCheck(pack.definition(), summary));
    }

    /** What the server runs, without looking at an instance that may be gone. */
    private static String describeStoredPack(final ResolvedPack pack) {
        final PackDefinition definition = pack.definition();
        final String packLine = definition.getDisplayName() + " \u00b7 Minecraft " + definition.minecraftVersion()
                + " \u00b7 " + definition.modLoader().getDisplayName();
        if (definition.serverFiles().isBuiltHere()) {
            return packLine + " \u00b7 " + pack.serverMods().size() + " mods, in server files ServerCraft built";
        }
        return packLine
                + (pack.serverMods().isEmpty() ? "" : " \u00b7 the server also installs " + pack.serverMods().stream()
                        .map(ModReference::displayName)
                        .collect(Collectors.joining(", ")));
    }

    private static String describeInstance(final InstanceInfo instance, final ResolvedPack pack) {
        if (pack.definition().serverFiles().isUnbuilt()) {
            return "Found " + pack.definition().getDisplayName() + " \u00b7 Minecraft " + instance.minecraftVersion()
                    + " \u00b7 " + instance.modLoader().getDisplayName() + " \u00b7 "
                    + instance.installedMods().size() + " mods. "
                    + (pack.definition().isOwnProfile()
                            ? "You put this profile together, so ServerCraft builds its server files."
                            : "Its author publishes no server files, so ServerCraft builds them.")
                    + " Saving shows you which mods go on the server.";
        }
        final Set<Integer> serverProjectIds = pack.serverMods().stream()
                .map(ModReference::projectId)
                .collect(Collectors.toSet());
        final List<String> addedServerModNames = instance.addedMods().stream()
                .filter(addedMod -> serverProjectIds.contains(addedMod.projectId()))
                .map(ModReference::displayName)
                .toList();
        final int unknownCount = pack.unknownMods().size();
        final int clientOnlyCount = instance.addedMods().size() - addedServerModNames.size() - unknownCount;
        final StringBuilder summary = new StringBuilder(
                "Found " + pack.definition().getDisplayName());
        if (instance.addedMods().isEmpty()) {
            summary.append(" \u00b7 no mods added on top of the pack");
        } else {
            if (!addedServerModNames.isEmpty()) {
                summary.append(" \u00b7 the server also installs ")
                        .append(String.join(", ", addedServerModNames));
            }
            if (clientOnlyCount > 0) {
                summary.append(" \u00b7 ").append(clientOnlyCount)
                        .append(clientOnlyCount == 1 ? " client-only mod" : " client-only mods")
                        .append(" left out");
            }
            if (unknownCount > 0) {
                summary.append(" \u00b7 saving asks you about ")
                        .append(pack.unknownMods().stream()
                                .map(ModReference::displayName)
                                .collect(Collectors.joining(", ")));
            }
        }
        return summary.toString();
    }

    private OperationResult<Void> storeApiKey(final String curseForgeApiKey) {
        return curseForgeApiKey.isBlank()
                ? OperationResult.success(null)
                : envFileService.writeEnvFile(
                        appPaths.getDataDirectory().resolve(".env"),
                        curseForgeApiKey.trim(),
                        envFileService.generateRconPassword());
    }

    /** Checked before anything is written, so a save without a key doesn't half-add a server. */
    private OperationResult<Void> requireApiKey(final String curseForgeApiKey) {
        if (!curseForgeApiKey.isBlank()) {
            return OperationResult.success(null);
        }
        return envFileService.readCurseForgeApiKey(appPaths.getDataDirectory().resolve(".env"))
                .flatMap(storedKey -> storedKey.isBlank()
                        ? OperationResult.failure(new UserFacingError(
                                "No CurseForge API key",
                                "Setup needs your own CurseForge API key to download the pack's files.",
                                "",
                                "Paste a key into the API key field, then save again. Create one at "
                                        + CURSEFORGE_API_KEYS_URL + "."))
                        : OperationResult.success(null));
    }
}
