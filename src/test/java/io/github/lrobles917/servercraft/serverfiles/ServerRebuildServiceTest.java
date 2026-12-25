package io.github.lrobles917.servercraft.serverfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.instance.InstanceFixtures;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.InstanceChange;
import io.github.lrobles917.servercraft.profile.ProfilePackService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.server.WorldFolderService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.WorldType;

class ServerRebuildServiceTest {

    private static final Map<Integer, ModSide> CONFIRMED_SIDES =
            Map.of(1, ModSide.BOTH, 2, ModSide.CLIENT, 3, ModSide.BOTH, 4, ModSide.CLIENT);

    @TempDir
    private Path instanceDirectory;
    @TempDir
    private Path homeDirectory;
    private ProfileStoreService profileStore;
    private ProfilePackService profilePackService;
    private ServerRebuildService rebuildService;
    private String serverId;
    private boolean isRunning;

    @BeforeEach
    void saveAServerBuiltHere() throws IOException {
        InstanceFixtures.writeOwnProfile(instanceDirectory);
        final AppPathsService appPaths = new AppPathsService(Map.of(), "Linux", homeDirectory);
        profileStore = new ProfileStoreService(appPaths);
        final ModClassificationService modClassificationService =
                ModClassificationService.createForConfigDirectory(appPaths.getConfigDirectory());
        final PackResolutionService packResolutionService = new PackResolutionService(
                modClassificationService, minecraftVersion -> OperationResult.success(21));
        profilePackService = new ProfilePackService(profileStore, packResolutionService);
        final ResolvedPack unbuiltPack = packResolutionService.resolvePack(Optional.of(instanceDirectory)).getValue();
        final PackBuild build = new PackBuildService(profileStore, modClassificationService,
                new ServerFilesBuildService(appPaths.getDataDirectory()))
                .buildPack(instanceDirectory, unbuiltPack, CONFIRMED_SIDES).getValue();
        assertTrue(profileStore.saveActiveServer(ServerSettings.defaultSettings()
                .createSettingsForNewServer(Optional.of(instanceDirectory), "My mix", WorldType.FROM_PACK),
                build.pack()).isSuccess());
        rebuildService = ServerRebuildService.createFor(appPaths, new WorldFolderService((timeout, command) -> {
            throw new IllegalStateException("no command is needed without Podman");
        }, () -> false), () -> OperationResult.success(isRunning));
        serverId = profileStore.readActiveProfileId().getValue();
    }

    private ServerProfile loadServer() {
        return profileStore.loadProfileById(serverId).getValue();
    }

    private void editInstance(final String oldText, final String newText) throws IOException {
        final Path instanceFile = instanceDirectory.resolve("minecraftinstance.json");
        final String instanceText = Files.readString(instanceFile);
        assertTrue(instanceText.contains(oldText));
        Files.writeString(instanceFile, instanceText.replace(oldText, newText));
    }

    private static List<String> getNames(final List<ModReference> mods) {
        return mods.stream().map(ModReference::displayName).toList();
    }

    @Test
    void aChangedInstanceIsNoticedAndRebuiltAfterACopy() throws IOException {
        assertEquals(Optional.empty(), profilePackService.findInstanceChange(loadServer()));
        final Path worldFile =
                profileStore.getHostPaths(loadServer()).serverWorldDirectory().resolve("world/level.dat");
        Files.createDirectories(worldFile.getParent());
        Files.writeString(worldFile, "the world");
        editInstance("\"addonID\": 1,", "\"addonID\": 5,");

        final InstanceChange change = profilePackService.findInstanceChange(loadServer()).orElseThrow();
        assertTrue(change.needsRebuild());
        assertEquals("Mods changed in your CurseForge instance: removed Big Machines;"
                + " new, for you to sort: Big Machines.", change.describe(loadServer().pack().orElseThrow()));

        final RebuildPlan plan = rebuildService.prepareRebuild(serverId).getValue();
        assertEquals(4, plan.review().suggestions().size());
        final Map<Integer, ModSide> newSides =
                Map.of(5, ModSide.BOTH, 2, ModSide.CLIENT, 3, ModSide.CLIENT, 4, ModSide.CLIENT);
        isRunning = true;
        final ServerProfile serverBefore = loadServer();
        assertEquals("The server is running",
                rebuildService.rebuildServer(plan, newSides, true).getError().getErrorTitle());
        assertEquals(serverBefore, loadServer());
        isRunning = false;

        final OperationResult<String> rebuildResult = rebuildService.rebuildServer(plan, newSides, true);

        assertTrue(rebuildResult.isSuccess(), () -> rebuildResult.getError().toString());
        assertEquals(List.of("Big Machines"), getNames(loadServer().pack().orElseThrow().serverMods()));
        assertEquals(Optional.empty(), profilePackService.findInstanceChange(loadServer()));
        final ServerProfile copy = profileStore.findProfile("My mix before rebuild").getValue();
        assertEquals(serverBefore.pack(), copy.pack());
        assertEquals("the world", Files.readString(
                profileStore.getHostPaths(copy).serverWorldDirectory().resolve("world/level.dat")));
        assertTrue(Files.exists(profileStore.getHostPaths(copy)
                .getServerFilesZip(copy.getPackDefinition().serverFiles())), "the copy still starts");
    }

    @Test
    void aModIsLeftOutWithoutTheInstanceAndPutBackFromIt() throws IOException {
        final ModReference library = new ModReference(3, 30, "Machine Library");
        final ServerProfile serverBefore = loadServer();
        final Path movedDirectory = instanceDirectory.resolveSibling(instanceDirectory.getFileName() + "-moved");
        Files.move(instanceDirectory, movedDirectory);
        try {
            assertTrue(rebuildService.leaveOutMods(serverId, List.of(library)).isSuccess());
            assertEquals(List.of("Big Machines"), getNames(loadServer().pack().orElseThrow().serverMods()));
            assertTrue(rebuildService.putBackMods(serverId, List.of(library)).isFailure());
        } finally {
            Files.move(movedDirectory, instanceDirectory);
        }
        assertTrue(rebuildService.findLeftOutJars(serverId).containsKey(library));
        // The answer is remembered for the next review.
        assertEquals(ModSide.CLIENT, rebuildService.prepareRebuild(serverId).getValue().review().suggestions().stream()
                .filter(suggestion -> suggestion.mod().equals(library)).findFirst().orElseThrow().side());

        assertTrue(rebuildService.putBackMods(serverId, List.of(library)).isSuccess());

        assertEquals(serverBefore.getPackDefinition().serverFiles(), loadServer().getPackDefinition().serverFiles());
        assertTrue(loadServer().pack().orElseThrow().serverMods().contains(library));
        assertFalse(loadServer().pack().orElseThrow().leftOutMods().contains(library));
    }

    @Test
    void anotherMinecraftVersionIsNeverAppliedToTheWorld() throws IOException {
        editInstance("1.21.1", "1.22");

        final InstanceChange change = profilePackService.findInstanceChange(loadServer()).orElseThrow();
        assertFalse(change.needsRebuild());
        assertFalse(change.canApply());
        assertEquals("Your instance holds another pack now",
                rebuildService.prepareRebuild(serverId).getError().getErrorTitle());
    }
}
