package io.github.lrobles917.servercraft.screens.server;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.settings.MemoryAllocation;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.MemoryConcern;
import io.github.lrobles917.servercraft.settings.MemoryGuidance;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.SettingsFileService;

/**
 * The logic behind the server screen's RAM control (#10): what amount Start would use
 * now and why, the concerns about an amount, and saving the owner's choice (a number,
 * or "auto" to follow the suggestion) to {@code server.json}. No JavaFX here.
 */
public final class ServerMemoryService implements Service {

    private final Path settingsFile;
    private final SettingsFileService settingsFileService;
    private final MemoryAllocationService memoryService;
    private final MemoryGuidance memoryGuidance;
    private final Map<String, String> environment;

    /**
     * @param settingsFile   the settings file the choice is saved in
     * @param memoryService  the RAM rules
     * @param memoryGuidance how much RAM the server's pack wants
     * @param environment    the process environment, for {@code SERVERCRAFT_MEMORY}
     */
    public ServerMemoryService(
            final Path settingsFile,
            final MemoryAllocationService memoryService,
            final MemoryGuidance memoryGuidance,
            final Map<String, String> environment) {
        this.settingsFile = Objects.requireNonNull(settingsFile, "settingsFile");
        this.settingsFileService = new SettingsFileService();
        this.memoryService = Objects.requireNonNull(memoryService, "memoryService");
        this.memoryGuidance = Objects.requireNonNull(memoryGuidance, "memoryGuidance");
        this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
    }

    /**
     * @return what the control should show now, or a readable error; never throws
     */
    public OperationResult<MemoryControlState> loadMemoryControlState() {
        final OperationResult<ServerSettings> settingsResult = settingsFileService.readSettings(settingsFile);
        if (settingsResult.isFailure()) {
            return OperationResult.failure(settingsResult.getError());
        }
        final OperationResult<MemoryAllocation> memoryResult = memoryService.resolveMemoryAllocation(
                settingsResult.getValue().memoryGigabytes(), environment, OptionalInt.empty(), memoryGuidance);
        if (memoryResult.isFailure()) {
            return OperationResult.failure(memoryResult.getError());
        }
        final MemoryAllocation memory = memoryResult.getValue();
        return OperationResult.success(new MemoryControlState(
                memory.gigabytes(),
                capitalizeReason(memory.reason()),
                memory.source(),
                findConcernMessages(memory.gigabytes())));
    }

    /**
     * @param gigabytes an amount the owner is looking at
     * @return the warnings for it on this machine now, ready to show; empty when fine
     */
    public List<String> findConcernMessages(final int gigabytes) {
        return memoryService.findMemoryConcerns(gigabytes, memoryGuidance).stream()
                .map(MemoryConcern::message)
                .toList();
    }

    /**
     * @param chosenGigabytes the owner's amount, or empty for "auto" (Use suggested)
     * @return success, or a readable error; never throws
     */
    public OperationResult<Void> saveMemoryChoice(final Optional<Integer> chosenGigabytes) {
        Objects.requireNonNull(chosenGigabytes, "chosenGigabytes");
        final OperationResult<ServerSettings> settingsResult = settingsFileService.readSettings(settingsFile);
        if (settingsResult.isFailure()) {
            return OperationResult.failure(settingsResult.getError());
        }
        return settingsFileService.writeSettings(
                settingsFile, settingsResult.getValue().withMemoryGigabytes(chosenGigabytes));
    }

    /**
     * @param reason a reason from the RAM rules, e.g. "suggested from 11.2 GB free"
     * @return the same with a capital first letter, e.g. "Suggested from 11.2 GB free"
     */
    static String capitalizeReason(final String reason) {
        if (reason.isEmpty()) {
            return reason;
        }
        return reason.substring(0, 1).toUpperCase(Locale.ROOT) + reason.substring(1);
    }
}
