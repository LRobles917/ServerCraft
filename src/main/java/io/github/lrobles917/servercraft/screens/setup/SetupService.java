package io.github.lrobles917.servercraft.screens.setup;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.compose.PlayitKeyFileService;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.InstanceReaderService;
import io.github.lrobles917.servercraft.pack.BuiltInPackSource;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.runtime.ProcessCommandRunner;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;

/**
 * Saves the setup screen's choices. The pack is resolved first, so a CurseForge
 * instance that can't be used changes nothing. Unknown added mods block the save: the
 * screen asks about them ({@link #findUnknownMods}, {@link #saveModSides}), never a
 * guess. Then come the active server's settings (#39), the {@code .env} once, the
 * playit.gg key (#8), and the generated compose.yaml with the RAM rules applied. On
 * success the server screen can Start.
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
    private final ProfileStoreService profileStore;
    private final EnvFileService envFileService;
    private final ComposeWriterService composeWriterService;
    private final ModClassificationService modClassificationService;
    private final PackResolutionService packResolutionService;
    private final MemoryAllocationService memoryService;
    private final PlayitKeyFileService playitKeyFileService;

    /**
     * @param appPaths              the per-OS paths the files are written into
     * @param addSelinuxMountLabel  true on Linux, where bind mounts need {@code :Z}
     */
    public SetupService(final AppPathsService appPaths, final boolean addSelinuxMountLabel) {
        this.appPaths = Objects.requireNonNull(appPaths, "appPaths");
        this.profileStore = new ProfileStoreService(appPaths);
        this.envFileService = new EnvFileService();
        this.composeWriterService = new ComposeWriterService(addSelinuxMountLabel);
        this.modClassificationService = new ModClassificationService(Optional.of(getOwnerModSidesFile()));
        this.packResolutionService = new PackResolutionService(modClassificationService);
        this.memoryService = MemoryAllocationService.createForThisComputer(new ProcessCommandRunner());
        this.playitKeyFileService = new PlayitKeyFileService();
    }

    /**
     * Saves without touching the playit.gg key.
     *
     * @param settings         the setup screen's choices, validated on save
     * @param curseForgeApiKey the user's own key; blank means "the stored one stays"
     * @return a one-line confirmation for the window, or a readable error; never throws
     */
    public OperationResult<String> saveSetup(final ServerSettings settings, final String curseForgeApiKey) {
        return saveSetup(settings, curseForgeApiKey, "", false);
    }

    /**
     * @return the pack the setup screen offers world types and a default name for; the
     *         built-in one until servers can have different packs (#41)
     */
    public PackDefinition getPackDefinition() {
        return BuiltInPackSource.getPackDefinition();
    }

    /**
     * @return the settings of the server the setup screen edits, the defaults before the
     *         first save; or a readable error
     */
    public OperationResult<ServerSettings> loadSettings() {
        return profileStore.loadActiveProfile().map(ServerProfile::settings);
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
     * @param settings         the setup screen's choices, validated on save
     * @param curseForgeApiKey the user's own key; blank means "the stored one stays"
     * @param playitSecretKey  a new playit.gg agent key; blank means "the stored one stays"
     * @param removePlayitKey  true to forget the stored playit.gg key, turning the tunnel off
     * @return a one-line confirmation for the window, or a readable error; never throws
     */
    public OperationResult<String> saveSetup(
            final ServerSettings settings,
            final String curseForgeApiKey,
            final String playitSecretKey,
            final boolean removePlayitKey) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(curseForgeApiKey, "curseForgeApiKey");
        Objects.requireNonNull(playitSecretKey, "playitSecretKey");
        final OperationResult<ResolvedPack> packResult =
                packResolutionService.resolvePack(settings.instanceDirectory());
        if (packResult.isFailure()) {
            return OperationResult.failure(new UserFacingError(
                    "Setup could not be saved",
                    packResult.getError().getErrorMessage(),
                    packResult.getError().getTechnicalDetail(),
                    packResult.getError().getSuggestedAction()));
        }
        final ResolvedPack pack = packResult.getValue();
        if (!pack.unknownMods().isEmpty()) {
            return OperationResult.failure(PackResolutionService.createUnknownModsError(pack.unknownMods()));
        }
        final OperationResult<HostPaths> hostPathsResult =
                profileStore.loadActiveProfile().map(profileStore::getHostPaths);
        if (hostPathsResult.isFailure()) {
            return OperationResult.failure(hostPathsResult.getError());
        }
        final HostPaths hostPaths = hostPathsResult.getValue();
        final OperationResult<Void> settingsWriteResult = profileStore.saveActiveSettings(settings);
        if (settingsWriteResult.isFailure()) {
            return OperationResult.failure(settingsWriteResult.getError());
        }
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
        final OperationResult<Void> composeWriteResult = composeWriterService.writeComposeFile(
                appPaths.getDataDirectory().resolve("compose.yaml"),
                settings, pack, memoryResult.getValue(), hostPaths, isTunnelOn);
        if (composeWriteResult.isFailure()) {
            return OperationResult.failure(composeWriteResult.getError());
        }
        final List<String> serverModNames = pack.serverMods().stream()
                .map(serverMod -> serverMod.displayName())
                .collect(Collectors.toList());
        return OperationResult.success(
                "Saved: " + pack.definition().packName() + " " + pack.definition().packVersion()
                        + (serverModNames.isEmpty() ? "" : " with " + String.join(", ", serverModNames))
                        + ", " + memoryResult.getValue().gigabytes() + " GB of RAM ("
                        + memoryResult.getValue().reason() + ")."
                        + describeInternetAccess(settings, isTunnelOn));
    }

    /**
     * Lists the added mods nobody has classified, so the screen can ask before saving.
     *
     * @param instanceDirectory the CurseForge instance the owner chose, or empty
     * @return the unknown mods, empty when there is nothing to ask; or a readable error;
     *         never throws
     */
    public OperationResult<List<ModReference>> findUnknownMods(final Optional<Path> instanceDirectory) {
        return packResolutionService.resolvePack(instanceDirectory).map(ResolvedPack::unknownMods);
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
     * Checks a folder the owner picked as their CurseForge instance, before anything is
     * saved, so the setup screen can say what it found.
     *
     * @param instanceDirectory the folder to check
     * @return one line naming the pack, the added mods the server gets and the ones saving
     *         will ask about, or a readable error (not an instance, or unreadable); never
     *         throws
     */
    public OperationResult<String> checkInstanceFolder(final Path instanceDirectory) {
        Objects.requireNonNull(instanceDirectory, "instanceDirectory");
        final OperationResult<InstanceInfo> instanceResult =
                new InstanceReaderService(instanceDirectory).readInstance();
        if (instanceResult.isFailure()) {
            return OperationResult.failure(instanceResult.getError());
        }
        final OperationResult<ResolvedPack> packResult =
                packResolutionService.resolvePack(Optional.of(instanceDirectory));
        if (packResult.isFailure()) {
            return OperationResult.failure(packResult.getError());
        }
        final ResolvedPack pack = packResult.getValue();
        final InstanceInfo instance = instanceResult.getValue();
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
                "Found " + instance.packName() + " " + instance.packVersion());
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
        return OperationResult.success(summary.toString());
    }

    private OperationResult<Void> storeApiKey(final String curseForgeApiKey) {
        if (!curseForgeApiKey.isBlank()) {
            return envFileService.writeEnvFile(
                    appPaths.getDataDirectory().resolve(".env"),
                    curseForgeApiKey.trim(),
                    envFileService.generateRconPassword());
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
