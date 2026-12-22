package io.github.lrobles917.servercraft.screens.setup;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.compose.EnvFileService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.InstanceReaderService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.SettingsFileService;

/**
 * Saves the setup screen's choices: the settings file first, then the pack as this
 * machine resolves it (unknown added mods block the save — the owner classifies them,
 * never a guess), then the {@code .env} once, then the generated compose.yaml with the
 * RAM rules applied. On success the server screen can Start.
 */
public final class SetupService implements Service {

    /**
     * The CurseForge console page where a user creates their own API key.
     */
    public static final String CURSEFORGE_API_KEYS_URL = "https://console.curseforge.com/#/api-keys";

    private final AppPathsService appPaths;
    private final SettingsFileService settingsFileService;
    private final EnvFileService envFileService;
    private final ComposeWriterService composeWriterService;
    private final PackResolutionService packResolutionService;
    private final MemoryAllocationService memoryService;

    /**
     * @param appPaths              the per-OS paths the files are written into
     * @param addSelinuxMountLabel  true on Linux, where bind mounts need {@code :Z}
     */
    public SetupService(final AppPathsService appPaths, final boolean addSelinuxMountLabel) {
        this.appPaths = Objects.requireNonNull(appPaths, "appPaths");
        this.settingsFileService = new SettingsFileService();
        this.envFileService = new EnvFileService();
        this.composeWriterService = new ComposeWriterService(addSelinuxMountLabel);
        this.packResolutionService = new PackResolutionService();
        this.memoryService = new MemoryAllocationService();
    }

    /**
     * @param settings         the setup screen's choices, validated on save
     * @param curseForgeApiKey the user's own key; blank means "the stored one stays"
     * @return a one-line confirmation for the window, or a readable error; never throws
     */
    public OperationResult<String> saveSetup(final ServerSettings settings, final String curseForgeApiKey) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(curseForgeApiKey, "curseForgeApiKey");
        final OperationResult<Void> settingsWriteResult =
                settingsFileService.writeSettings(appPaths.getConfigDirectory().resolve("server.json"), settings);
        if (settingsWriteResult.isFailure()) {
            return OperationResult.failure(settingsWriteResult.getError());
        }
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
            return OperationResult.failure(createUnknownModsError(pack.unknownMods()));
        }
        final OperationResult<Void> envWriteResult = storeApiKey(curseForgeApiKey);
        if (envWriteResult.isFailure()) {
            return OperationResult.failure(envWriteResult.getError());
        }
        final OperationResult<MemoryAllocation> memoryResult = memoryService.resolveMemoryAllocation(
                settings.memoryGigabytes(), System.getenv(), OptionalInt.empty());
        if (memoryResult.isFailure()) {
            return OperationResult.failure(memoryResult.getError());
        }
        final HostPaths hostPaths = new HostPaths(
                appPaths.getDataDirectory(), appPaths.getCacheDirectory());
        final OperationResult<Void> composeWriteResult = composeWriterService.writeComposeFile(
                appPaths.getDataDirectory().resolve("compose.yaml"),
                settings, pack, memoryResult.getValue(), hostPaths);
        if (composeWriteResult.isFailure()) {
            return OperationResult.failure(composeWriteResult.getError());
        }
        final List<String> serverModNames = pack.serverMods().stream()
                .map(serverMod -> serverMod.displayName())
                .collect(Collectors.toList());
        return OperationResult.success(
                "Saved: " + pack.profile().packName() + " " + pack.profile().packVersion()
                        + (serverModNames.isEmpty() ? "" : " with " + String.join(", ", serverModNames))
                        + ", " + memoryResult.getValue().gigabytes() + " GB of RAM ("
                        + memoryResult.getValue().reason() + ").");
    }

    /**
     * Checks a folder the owner picked as their CurseForge instance, before anything is
     * saved, so the setup screen can say what it found.
     *
     * @param instanceDirectory the folder to check
     * @return one line naming the pack and the added mods the server gets, or a readable
     *         error (not an instance, unreadable, or added mods nobody has classified);
     *         never throws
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
        if (!pack.unknownMods().isEmpty()) {
            return OperationResult.failure(createUnknownModsError(pack.unknownMods()));
        }
        final InstanceInfo instance = instanceResult.getValue();
        final Set<Integer> serverProjectIds = pack.serverMods().stream()
                .map(ModReference::projectId)
                .collect(Collectors.toSet());
        final List<String> addedServerModNames = instance.addedMods().stream()
                .filter(addedMod -> serverProjectIds.contains(addedMod.projectId()))
                .map(ModReference::displayName)
                .toList();
        final int clientOnlyCount = instance.addedMods().size() - addedServerModNames.size();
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
        }
        return OperationResult.success(summary.toString());
    }

    private static UserFacingError createUnknownModsError(final List<ModReference> unknownMods) {
        final String unknownNames = unknownMods.stream()
                .map(unknownMod -> unknownMod.displayName() + " (" + unknownMod.projectId() + ")")
                .collect(Collectors.joining(", "));
        return new UserFacingError(
                "Mods need classifying",
                "These added mods are in no side list, so ServerCraft cannot tell"
                        + " whether friends need them too: " + unknownNames + ".",
                "",
                "Add them to mod-sides.json in ServerCraft's config folder"
                        + " (\"both\", \"client\", \"server\" or \"shaderpack\"), then save again.");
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
