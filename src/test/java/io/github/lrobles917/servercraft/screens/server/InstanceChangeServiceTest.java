package io.github.lrobles917.servercraft.screens.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.instance.InstanceFixtures;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import io.github.lrobles917.servercraft.profile.ProfileStoreService;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link InstanceChangeService}: the notice is about the active server, and the answers and
 * the update it leads to are stored where the next start reads them.
 */
class InstanceChangeServiceTest {

    @Test
    void aNewModIsNoticedSortedAndStored(@TempDir final Path homeDirectory) throws IOException {
        final Path instanceDirectory = homeDirectory.resolve("Odyssey");
        InstanceFixtures.writeOtherPack(instanceDirectory, "");
        final AppPathsService appPaths = new AppPathsService(
                Map.of("HOME", homeDirectory.toString(),
                        "XDG_CONFIG_HOME", homeDirectory.resolve("config").toString()),
                "Linux", homeDirectory);
        final ProfileStoreService profileStore = new ProfileStoreService(appPaths);
        final InstanceChangeService changeService =
                new InstanceChangeService(profileStore, appPaths.getConfigDirectory());
        assertEquals(Optional.empty(), changeService.findNotice().getValue(), "before setup");
        final ResolvedPack pack = new PackResolutionService(
                new ModClassificationService(), minecraftVersion -> OperationResult.success(21))
                .resolvePack(Optional.of(instanceDirectory)).getValue();
        assertTrue(profileStore.saveActiveServer(ServerSettings.defaultSettings().createSettingsForNewServer(
                Optional.of(instanceDirectory), "Our server", WorldType.FROM_PACK), pack).isSuccess());
        assertEquals(Optional.empty(), changeService.findNotice().getValue());

        InstanceFixtures.writeOtherPack(instanceDirectory, """
                { "addonID": 999999, "name": "Mystery Mod", "installedFile": { "id": 111 } }
                """);
        final InstanceChangeService.Notice notice = changeService.findNotice().getValue().orElseThrow();
        assertTrue(notice.message().contains("Mystery Mod"), notice.message());
        assertTrue(changeService.applyChange(notice).isFailure(), "it has to be sorted first");

        assertTrue(changeService.saveModSides(Map.of(999999, ModSide.BOTH)).isSuccess());
        final OperationResult<String> applyResult = changeService.applyChange(notice);

        assertTrue(applyResult.isSuccess(), () -> applyResult.getError().toString());
        assertEquals(List.of(new ModReference(999999, 111, "Mystery Mod")),
                profileStore.loadActiveProfile().getValue().pack().orElseThrow().serverMods());
        assertEquals(Optional.empty(), changeService.findNotice().getValue());
    }
}
