package io.github.lrobles917.servercraft.screens.servers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.SizeText;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.server.ServerDuplicationService;
import io.github.lrobles917.servercraft.server.WorldFolderService;
import io.github.lrobles917.servercraft.serverfiles.PackBuildService;
import io.github.lrobles917.servercraft.serverfiles.ServerFilesBuildService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ServersService}: the cards, and that duplicating and deleting only touch the
 * server they are about.
 */
class ServersServiceTest {

    private static final ResolvedPack BUILT_IN_PACK =
            new PackResolutionService(new ModClassificationService()).resolvePack(Optional.empty()).getValue();

    @TempDir
    Path homeDirectory;

    private ProfileStoreService profileStore;
    private ServersService serversService;
    private String firstId;
    private String secondId;
    private Path firstWorldFile;
    private OperationResult<Boolean> runningAnswer = OperationResult.success(false);

    @BeforeEach
    void saveTwoServers() throws IOException {
        final AppPathsService appPaths = new AppPathsService(
                Map.of("HOME", homeDirectory.toString(),
                        "XDG_CONFIG_HOME", homeDirectory.resolve("config").toString(),
                        "XDG_DATA_HOME", homeDirectory.resolve("data").toString(),
                        "XDG_CACHE_HOME", homeDirectory.resolve("cache").toString()),
                "Linux", homeDirectory);
        profileStore = new ProfileStoreService(appPaths);
        final ServerSettings settings = new ServerSettings(
                Optional.empty(), Optional.of(9), WorldType.SKY_VAULTS, 25565, 24454, "Our vault server",
                List.of("PlayerOne"), List.of(), Optional.of("normal"), Optional.of(10));
        assertTrue(profileStore.saveActiveServer(settings, BUILT_IN_PACK).isSuccess());
        firstId = profileStore.readActiveProfileId().getValue();
        secondId = profileStore.createProfile(
                "Second world", settings.withMemoryGigabytes(Optional.empty()), BUILT_IN_PACK).getValue().id();
        firstWorldFile = writeWorldFile(firstId);
        final WorldFolderService worldFolderService = new WorldFolderService((timeout, command) -> {
            throw new IllegalStateException("no command is needed without Podman");
        }, () -> false);
        final ModClassificationService modClassificationService = new ModClassificationService();
        serversService = new ServersService(
                profileStore,
                new ServerDuplicationService(
                        profileStore,
                        new ProfilePackService(profileStore, new PackResolutionService(modClassificationService)),
                        worldFolderService,
                        () -> runningAnswer),
                new PackBuildService(profileStore, modClassificationService,
                        new ServerFilesBuildService(appPaths.getDataDirectory())),
                worldFolderService,
                () -> runningAnswer);
    }

    private Path getWorldDirectory(final String id) {
        return profileStore.getHostPaths(profileStore.loadProfileById(id).getValue()).serverWorldDirectory();
    }

    private Path writeWorldFile(final String id) throws IOException {
        final Path worldFile = getWorldDirectory(id).resolve("world/level.dat");
        Files.createDirectories(worldFile.getParent());
        return Files.writeString(worldFile, "world of " + id);
    }

    private List<String> listNames() {
        return serversService.listServers().getValue().stream().map(ServerSummary::name).toList();
    }

    @Test
    void eachServerGetsACard() {
        runningAnswer = OperationResult.success(true);
        final String packLine = "Vault Hunters Third Edition Remastered 4.0.3 \u00b7 Minecraft 1.18.2 \u00b7 Forge";

        assertEquals(List.of(
                new ServerSummary(secondId, "Second world", false, false, packLine,
                        "RAM chosen at each start", false, Optional.empty()),
                new ServerSummary(firstId, "Vault Hunters Third Edition Remastered", true, true, packLine,
                        "9 GB of RAM", false, Optional.empty())),
                serversService.listServers().getValue());
        assertEquals("no world yet", serversService.describeFiles(secondId).getValue());
        assertEquals("1 MB on disk \u00b7 never ran", serversService.describeFiles(firstId).getValue());
    }

    @Test
    void aBrokenServerSaysWhyAndTheListWorksWithoutAnEngine() throws IOException {
        runningAnswer = OperationResult.failure(new UserFacingError("No engine", "None.", "", ""));
        Files.writeString(homeDirectory.resolve("config/servercraft/profiles/" + secondId + "/profile.json"), "{ oops");

        final List<ServerSummary> servers = serversService.listServers().getValue();

        assertEquals(2, servers.size());
        assertEquals(1, servers.stream().filter(server -> server.problem().isPresent()).count());
    }

    @Test
    void aCopyHasTheSamePackSettingsAndWorld() throws IOException {
        final String copyName = serversService.suggestCopyName("Vault Hunters Third Edition Remastered");

        assertEquals(copyName, serversService.duplicateServer(firstId, copyName, true).getValue());

        final ServerProfile copy = profileStore.findProfile(copyName).getValue();
        final ServerProfile source = profileStore.loadProfileById(firstId).getValue();
        assertEquals(source.settings(), copy.settings());
        assertEquals(source.pack(), copy.pack());
        final Path copiedFile = getWorldDirectory(copy.id()).resolve("world/level.dat");
        assertEquals("world of " + firstId, Files.readString(copiedFile));
        Files.writeString(copiedFile, "changed");
        assertEquals("world of " + firstId, Files.readString(firstWorldFile));
        assertEquals(firstId, profileStore.readActiveProfileId().getValue());
    }

    @Test
    void aRunningServersWorldIsNotCopiedButItsSettingsCanBe() {
        for (final OperationResult<Boolean> answer : List.of(OperationResult.success(true),
                OperationResult.<Boolean>failure(new UserFacingError("No engine", "None.", "", "")))) {
            runningAnswer = answer;
            assertTrue(serversService.duplicateServer(firstId, "Copy", true).isFailure());
        }
        assertEquals(2, listNames().size());

        assertTrue(serversService.duplicateServer(firstId, "Copy", false).isSuccess());
        assertFalse(Files.exists(getWorldDirectory("copy")));
        assertTrue(serversService.duplicateServer(firstId, "copy", false).isFailure(), "the name is taken");
    }

    @Test
    void deletingTakesTheWorldAndLeavesTheOtherServer() throws IOException {
        final Path secondWorldFile = writeWorldFile(secondId);
        assertEquals(Optional.of("1 MB"), serversService.readSize(secondId).getValue());

        assertTrue(serversService.deleteServer(firstId).isFailure(), "the active one stays");
        assertTrue(serversService.deleteServer(secondId).isSuccess());

        assertFalse(Files.exists(secondWorldFile));
        assertTrue(Files.exists(firstWorldFile));
        assertEquals(List.of("Vault Hunters Third Edition Remastered"), listNames());
        assertTrue(serversService.deleteServer(secondId).isFailure(), "it is already gone");
    }

    @Test
    void theFirstServerCanBeDeletedOnceAnotherIsActive() throws IOException {
        final Path secondWorldFile = writeWorldFile(secondId);
        assertTrue(profileStore.saveActiveProfile(profileStore.loadProfileById(secondId).getValue()).isSuccess());

        assertTrue(serversService.deleteServer(firstId).isSuccess());

        assertFalse(Files.exists(firstWorldFile));
        assertTrue(Files.exists(secondWorldFile));
        assertEquals(List.of("Second world"), listNames());
    }

    @Test
    void sizesReadLikeTheRestOfTheApp() {
        assertEquals("1 MB", SizeText.format(1));
        assertEquals("297 MB", SizeText.format(297_300_000L));
        assertEquals("2.3 GB", SizeText.format(2_310_000_000L));
    }
}
