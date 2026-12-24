package io.github.lrobles917.servercraft.server;

import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.compose.HostPaths;
import io.github.lrobles917.servercraft.compose.PlayitKeyFileService;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;

/**
 * The last step before every Start, from the window or headless: resolve the heap by
 * the #10 priority order with the free RAM as it is right now, and rewrite
 * {@code compose.yaml} with it, so the container runs with the amount the owner saw.
 * The playit.gg tunnel agent is included exactly when its key is stored (#8). Nothing
 * here asks a question; warnings are preflight's job.
 */
public final class StartPreparationService implements Service {

    private final HostPaths hostPaths;
    private final ComposeWriterService composeWriterService;
    private final MemoryAllocationService memoryService;
    private final PackResolutionService packResolutionService;
    private final Map<String, String> environment;
    private final PlayitKeyFileService playitKeyFileService = new PlayitKeyFileService();

    /**
     * @param hostPaths             where the server's files live
     * @param composeWriterService  writes the compose file (per-OS mount options)
     * @param memoryService         the RAM rules
     * @param packResolutionService the pack for this machine
     * @param environment           the process environment, for {@code SERVERCRAFT_MEMORY}
     */
    public StartPreparationService(
            final HostPaths hostPaths,
            final ComposeWriterService composeWriterService,
            final MemoryAllocationService memoryService,
            final PackResolutionService packResolutionService,
            final Map<String, String> environment) {
        this.hostPaths = Objects.requireNonNull(hostPaths, "hostPaths");
        this.composeWriterService = Objects.requireNonNull(composeWriterService, "composeWriterService");
        this.memoryService = Objects.requireNonNull(memoryService, "memoryService");
        this.packResolutionService = Objects.requireNonNull(packResolutionService, "packResolutionService");
        this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
    }

    /**
     * @param settings            the saved settings
     * @param memoryFlagGigabytes a headless start's {@code --memory} flag, when given
     * @return the heap the container will run with and why, after compose.yaml has been
     *         rewritten with it; or a readable error; never throws
     */
    public OperationResult<MemoryAllocation> prepareComposeFile(
            final ServerSettings settings, final OptionalInt memoryFlagGigabytes) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(memoryFlagGigabytes, "memoryFlagGigabytes");
        final OperationResult<ResolvedPack> packResult =
                packResolutionService.resolvePack(settings.instanceDirectory());
        if (packResult.isFailure()) {
            return OperationResult.failure(packResult.getError());
        }
        final ResolvedPack pack = packResult.getValue();
        if (!pack.unknownMods().isEmpty()) {
            return OperationResult.failure(PackResolutionService.createUnknownModsError(pack.unknownMods()));
        }
        final OperationResult<MemoryAllocation> memoryResult = memoryService.resolveMemoryAllocation(
                settings.memoryGigabytes(), environment, memoryFlagGigabytes, pack.definition().memoryGuidance());
        if (memoryResult.isFailure()) {
            return memoryResult;
        }
        final MemoryAllocation memory = memoryResult.getValue();
        final OperationResult<Void> writeResult = composeWriterService.writeComposeFile(
                hostPaths.serverDataDirectory().resolve("compose.yaml"), settings, pack, memory, hostPaths,
                playitKeyFileService.isKeyStored(hostPaths.getPlayitSecretKeyFile()));
        if (writeResult.isFailure()) {
            return OperationResult.failure(writeResult.getError());
        }
        return OperationResult.success(memory);
    }
}
