package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ServerSwapService}: the running server is stopped before the other becomes the
 * active one, and stays active when anything goes wrong.
 */
class ServerSwapServiceTest {

    private static final ResolvedPack BUILT_IN_PACK =
            new PackResolutionService(new ModClassificationService()).resolvePack(Optional.empty()).getValue();

    @TempDir
    Path homeDirectory;

    private final FakeEngine engine = new FakeEngine();
    private ProfileStoreService profileStore;
    private ServerSwapService swapService;
    private String firstId;
    private String secondId;

    /** A server that runs until {@code compose down}, unless stopping is made to fail. */
    private static final class FakeEngine implements CommandRunner {
        private final List<String> composeActions = new ArrayList<>();
        private boolean isRunning = true;
        private boolean canStop = true;

        @Override
        public OperationResult<CommandOutput> run(final Duration timeout, final List<String> command) {
            final String commandLine = String.join(" ", command);
            if (commandLine.contains("State.Running")) {
                return OperationResult.success(new CommandOutput(0, String.valueOf(isRunning)));
            }
            if (commandLine.contains("rcon-cli")) {
                return OperationResult.success(new CommandOutput(0, "There are 1 of a max of 20 players online\n"));
            }
            composeActions.add(command.getLast());
            if (canStop) {
                isRunning = false;
            }
            return OperationResult.success(new CommandOutput(canStop ? 0 : 1, ""));
        }
    }

    @BeforeEach
    void saveTwoServers() {
        profileStore = new ProfileStoreService(new AppPathsService(
                Map.of("HOME", homeDirectory.toString(),
                        "XDG_CONFIG_HOME", homeDirectory.resolve("config").toString(),
                        "XDG_DATA_HOME", homeDirectory.resolve("data").toString(),
                        "XDG_CACHE_HOME", homeDirectory.resolve("cache").toString()),
                "Linux", homeDirectory));
        final ServerSettings settings = new ServerSettings(
                Optional.empty(), Optional.of(9), WorldType.SKY_VAULTS, 25565, 24454, "Our vault server",
                List.of("PlayerOne"), List.of(), Optional.of("normal"), Optional.of(10));
        assertTrue(profileStore.saveActiveServer(settings, BUILT_IN_PACK).isSuccess());
        firstId = profileStore.readActiveProfileId().getValue();
        secondId = profileStore.createProfile("Second world", settings, BUILT_IN_PACK).getValue().id();
        final ProfilePackService packService =
                new ProfilePackService(profileStore, new PackResolutionService(new ModClassificationService()));
        final ContainerCommandService containerCommands = new ContainerCommandService(
                engine, List.of("podman", "compose"), homeDirectory.resolve("data/servercraft/compose.yaml"));
        swapService = new ServerSwapService(profileStore, packService,
                new ProfileSwitchService(profileStore, containerCommands::isContainerRunning,
                        new ComposeWriterService(true),
                        new MemoryAllocationService(() -> "MemAvailable:   11739612 kB\n", OptionalLong::empty),
                        packService, Map.of()),
                containerCommands);
    }

    private String readActiveId() {
        return profileStore.readActiveProfileId().getValue();
    }

    @Test
    void theQuestionNamesBothServersAndWhoIsOnline() {
        assertEquals(new SwapQuestion(secondId, "Second world", "Vault Hunters Third Edition Remastered", true,
                "There are 1 of a max of 20 players online"), swapService.prepareSwap(secondId).getValue());

        engine.isRunning = false;
        assertEquals("", swapService.prepareSwap(secondId).getValue().playersLine());
        assertEquals(firstId, readActiveId());
    }

    @Test
    void swappingStopsTheRunningServerThenSwitches() {
        final OperationResult<ServerProfile> swapResult = swapService.swapTo(secondId);

        assertTrue(swapResult.isSuccess(), () -> swapResult.getError().toString());
        assertEquals(1, engine.composeActions.size());
        assertEquals(secondId, readActiveId());

        assertTrue(swapService.swapTo(firstId).isSuccess());
        assertEquals(1, engine.composeActions.size(), "nothing ran, so nothing was stopped");
        assertEquals(firstId, readActiveId());
    }

    @Test
    void whenStoppingFailsNothingIsSwitched() {
        engine.canStop = false;

        assertTrue(swapService.swapTo(secondId).isFailure());

        assertEquals(firstId, readActiveId());
    }

    @Test
    void aServerThatCantBeReadIsRefusedBeforeAnythingStops() throws IOException {
        Files.writeString(homeDirectory.resolve("config/servercraft/profiles/" + secondId + "/profile.json"), "{ oops");

        assertTrue(swapService.prepareSwap(secondId).isFailure());
        assertTrue(swapService.swapTo(secondId).isFailure());
        assertTrue(swapService.swapTo("no-such-server").isFailure());

        assertEquals(List.of(), engine.composeActions);
        assertEquals(firstId, readActiveId());
    }
}
