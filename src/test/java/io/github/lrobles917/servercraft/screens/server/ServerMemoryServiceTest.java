package io.github.lrobles917.servercraft.screens.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.pack.BuiltInPackSource;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.MemorySource;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.TunnelAddresses;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ServerMemoryService}: the RAM control shows the amount Start would use and
 * why, warns about it, and saves a number or "auto".
 */
class ServerMemoryServiceTest {

    /** 11.2 GB free: the suggestion is 8 GB. */
    private static final String MEMINFO_11_GB_FREE = "MemAvailable:   11739612 kB\n";

    private static ProfileStoreService profileStoreAt(final Path configHome) {
        return new ProfileStoreService(new AppPathsService(
                Map.of("HOME", configHome.toString(), "XDG_CONFIG_HOME", configHome.toString()),
                "Linux", configHome));
    }

    private static ServerMemoryService serviceAt(
            final Path configHome, final String meminfoText, final Map<String, String> environment) {
        final ProfileStoreService profileStore = profileStoreAt(configHome);
        assertTrue(profileStore.saveActiveSettings(ServerSettings.defaultSettings()).isSuccess());
        return new ServerMemoryService(
                profileStore, new MemoryAllocationService(() -> meminfoText, OptionalLong::empty),
                BuiltInPackSource.getPackDefinition().memoryGuidance(), environment);
    }

    @Test
    void autoShowsTheSuggestionAndItsReason(@TempDir final Path configDirectory) {
        final OperationResult<MemoryControlState> stateResult =
                serviceAt(configDirectory, MEMINFO_11_GB_FREE, Map.of())
                        .loadMemoryControlState();

        assertTrue(stateResult.isSuccess());
        assertEquals(new MemoryControlState(8, "Suggested from 11.2 GB free", MemorySource.SUGGESTED, List.of()),
                stateResult.getValue());
        assertFalse(stateResult.getValue().isChosenByOwner());
    }

    @Test
    void unreadableFreeMemoryShowsEightGigabytesAndWhy(@TempDir final Path configDirectory) {
        final MemoryControlState state = serviceAt(configDirectory, null, Map.of())
                .loadMemoryControlState().getValue();

        assertEquals(8, state.gigabytes());
        assertEquals("Couldn't read free memory, so the default of 8 GB is used", state.reasonText());
        assertEquals(MemorySource.FALLBACK, state.source());
    }

    @Test
    void savingTheRamKeepsTheTunnelAddresses(@TempDir final Path configDirectory) {
        final TunnelAddresses tunnelAddresses =
                new TunnelAddresses(Optional.of("edu-cgi.tun.ply.gg"), Optional.of("edu-imported.tun.ply.gg:49253"));
        final ServerMemoryService service = serviceAt(configDirectory, MEMINFO_11_GB_FREE, Map.of());
        final ServerSettings defaults = ServerSettings.defaultSettings();
        assertTrue(profileStoreAt(configDirectory).saveActiveSettings(new ServerSettings(
                defaults.instanceDirectory(), defaults.memoryGigabytes(), defaults.worldType(), defaults.gamePort(),
                defaults.voicePort(), defaults.motd(), defaults.whitelistedPlayers(), defaults.operators(),
                defaults.difficulty(), defaults.viewDistance(), tunnelAddresses)).isSuccess());

        assertTrue(service.saveMemoryChoice(Optional.of(8)).isSuccess());

        final ServerSettings savedSettings = profileStoreAt(configDirectory).loadActiveProfile().getValue().settings();
        assertEquals(Optional.of(8), savedSettings.memoryGigabytes());
        assertEquals(tunnelAddresses, savedSettings.tunnelAddresses());
    }

    @Test
    void aSavedChoiceIsShownAsTheOwnersAndUseSuggestedUndoesIt(@TempDir final Path configDirectory) {
        final ServerMemoryService service =
                serviceAt(configDirectory, MEMINFO_11_GB_FREE, Map.of());

        assertTrue(service.saveMemoryChoice(Optional.of(10)).isSuccess());
        final MemoryControlState chosenState = service.loadMemoryControlState().getValue();
        assertEquals(10, chosenState.gigabytes());
        assertEquals("Chosen by you", chosenState.reasonText());
        assertTrue(chosenState.isChosenByOwner());
        assertEquals(List.of("10 GB of RAM may not fit: only about 11 GB is free."), chosenState.concernMessages());

        assertTrue(service.saveMemoryChoice(Optional.empty()).isSuccess());
        assertEquals(MemorySource.SUGGESTED, service.loadMemoryControlState().getValue().source());
    }

    @Test
    void theEnvironmentVariableLocksTheControl(@TempDir final Path configDirectory) {
        final MemoryControlState state = serviceAt(
                configDirectory, MEMINFO_11_GB_FREE, Map.of("SERVERCRAFT_MEMORY", "6G"))
                .loadMemoryControlState().getValue();

        assertEquals(6, state.gigabytes());
        assertEquals("Set by SERVERCRAFT_MEMORY", state.reasonText());
        assertTrue(state.isLockedByEnvironment());
    }

    @Test
    void smallAmountsWarnAboutLag(@TempDir final Path configDirectory) {
        final List<String> concerns = serviceAt(configDirectory, "MemAvailable: 31000000 kB", Map.of())
                .findConcernMessages(5);

        assertEquals(1, concerns.size());
        assertTrue(concerns.getFirst().contains("lag or crash"));
    }
}
