package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.compose.ComposeWriterService;
import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.settings.MemoryAllocationService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ProfileSwitchService}: compose.yaml follows the active server, both ways, and
 * nothing changes while a server runs or when that can't be told.
 */
class ProfileSwitchServiceTest {

    private static final String SECOND_NAME = "Second world";
    private static final ResolvedPack BUILT_IN_PACK =
            new PackResolutionService(new ModClassificationService()).resolvePack(Optional.empty()).getValue();

    @TempDir
    Path homeDirectory;

    private Path composeFile;
    private Path dataDirectory;
    private Path configDirectory;
    private ProfileStoreService profileStore;
    private String firstId;
    private OperationResult<Boolean> runningAnswer = OperationResult.success(false);

    @BeforeEach
    void setUp() {
        configDirectory = homeDirectory.resolve("config/servercraft");
        dataDirectory = homeDirectory.resolve("data/servercraft");
        composeFile = dataDirectory.resolve("compose.yaml");
        profileStore = new ProfileStoreService(new AppPathsService(
                Map.of("HOME", homeDirectory.toString(),
                        "XDG_CONFIG_HOME", homeDirectory.resolve("config").toString(),
                        "XDG_DATA_HOME", homeDirectory.resolve("data").toString(),
                        "XDG_CACHE_HOME", homeDirectory.resolve("cache").toString()),
                "Linux", homeDirectory));
        assertTrue(profileStore.saveActiveSettings(new ServerSettings(
                Optional.empty(), Optional.of(9), WorldType.SKY_VAULTS, 25565, 24454, "Our vault server",
                List.of("PlayerOne"), List.of(), Optional.of("normal"), Optional.of(10))).isSuccess());
        firstId = profileStore.readActiveProfileId().getValue();
        assertTrue(profileStore.createProfile(SECOND_NAME,
                profileStore.loadActiveProfile().getValue().settings().createSettingsForNewServer(
                        Optional.empty(), SECOND_NAME, WorldType.SKY_VAULTS), BUILT_IN_PACK).isSuccess());
    }

    private OperationResult<ServerProfile> switchTo(final String nameOrId) {
        return new ProfileSwitchService(
                profileStore, () -> runningAnswer, new ComposeWriterService(true),
                new MemoryAllocationService(() -> "MemAvailable:   11739612 kB\n", OptionalLong::empty),
                new ProfilePackService(profileStore, new PackResolutionService(new ModClassificationService())),
                Map.of())
                .switchToProfile(nameOrId);
    }

    @Test
    void switchingThereAndBackGivesTheSameComposeFile() throws IOException {
        final String secondMount = "- " + dataDirectory.resolve("servers/second-world/data") + ":/data:Z";
        final String firstMount = "- " + dataDirectory.resolve("data") + ":/data:Z";

        assertTrue(switchTo(SECOND_NAME).isSuccess());
        final String secondCompose = Files.readString(composeFile);
        assertEquals("second-world", profileStore.loadActiveProfile().getValue().id());
        assertTrue(secondCompose.contains(secondMount), secondCompose);
        assertFalse(secondCompose.contains(firstMount), secondCompose);
        assertTrue(secondCompose.contains("MOTD: \"Second world\""));
        assertTrue(secondCompose.contains("MEMORY: 8G"));

        assertTrue(switchTo(firstId).isSuccess());
        final String firstCompose = Files.readString(composeFile);
        assertEquals(firstId, profileStore.loadActiveProfile().getValue().id());
        assertTrue(firstCompose.contains(firstMount), firstCompose);
        assertTrue(firstCompose.contains("MOTD: \"Our vault server\""));
        assertTrue(firstCompose.contains("MEMORY: 9G"));

        assertTrue(switchTo(SECOND_NAME).isSuccess());
        assertEquals(secondCompose, Files.readString(composeFile));
    }

    @Test
    void aRunningServerIsNeverSwitchedAwayFrom() {
        runningAnswer = OperationResult.success(true);

        final OperationResult<ServerProfile> switchResult = switchTo(SECOND_NAME);

        assertTrue(switchResult.isFailure());
        assertEquals("A server is running", switchResult.getError().getErrorTitle());
        assertNothingChanged();
        assertTrue(switchTo(firstId).isSuccess(), "the active one is already active");
    }

    @Test
    void notKnowingWhetherAServerRunsIsARefusalToo() {
        runningAnswer = OperationResult.failure(new UserFacingError("Docker isn't answering", "x", "", ""));

        assertEquals("Docker isn't answering", switchTo(SECOND_NAME).getError().getErrorTitle());
        assertNothingChanged();
    }

    @Test
    void anUnknownNameListsTheServersThereAre() {
        final OperationResult<ServerProfile> switchResult = switchTo("Third world");

        assertTrue(switchResult.getError().getErrorMessage().contains("Third world"));
        assertTrue(switchResult.getError().getSuggestedAction().contains(SECOND_NAME));
        assertNothingChanged();
    }

    @Test
    void switchingIsTheWayOutOfABrokenActiveServer() throws IOException {
        Files.writeString(configDirectory.resolve("profiles").resolve(firstId).resolve("profile.json"), "{ oops");

        assertTrue(switchTo(SECOND_NAME).isSuccess());

        assertEquals("second-world", profileStore.loadActiveProfile().getValue().id());
        assertTrue(switchTo(firstId).isFailure());
        assertEquals("second-world", profileStore.loadActiveProfile().getValue().id());
    }

    private void assertNothingChanged() {
        assertEquals(firstId, profileStore.readActiveProfileId().getValue());
        assertFalse(Files.exists(composeFile));
    }
}
