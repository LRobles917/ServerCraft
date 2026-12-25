package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.instance.InstanceFixtures;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.pack.ServerFiles;
import io.github.lrobles917.servercraft.profile.ServerProfile;
import io.github.lrobles917.servercraft.settings.ServerSettings;
import io.github.lrobles917.servercraft.settings.TunnelAddresses;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link JoinTextService}: friends get the exact pack, the mods they need, and the address.
 */
class JoinTextServiceTest {

    private static ServerProfile serverWith(final TunnelAddresses tunnelAddresses) {
        final ResolvedPack pack =
                new PackResolutionService(new ModClassificationService()).resolvePack(Optional.empty()).getValue();
        return new ServerProfile("vault", "Vault nights", "data", new ServerSettings(
                Optional.empty(), Optional.empty(), WorldType.SKY_VAULTS, 25565, 24454, "Hello",
                List.of(), List.of(), Optional.empty(), Optional.empty(), tunnelAddresses), Optional.of(pack));
    }

    @Test
    void theMessageHasThePackTheModsToAddAndTheAddress() {
        final String joinText = new JoinTextService(new ModClassificationService())
                .createJoinText(serverWith(new TunnelAddresses(
                        Optional.of("example.joinmc.link"), Optional.empty())))
                .getValue();

        assertEquals("""
                Join "Vault nights" in Minecraft

                Pack: Vault Hunters Third Edition Remastered 4.0.3 (exactly this version)
                https://www.curseforge.com/projects/1503412
                Minecraft 1.18.2, Forge 40.3.11

                Also add these mods to it:
                - Carry On, file 5141758: https://www.curseforge.com/projects/274259
                - Armor Auto Swap, file 5766975: https://www.curseforge.com/projects/1023364

                Address: example.joinmc.link
                """, joinText);
    }

    @Test
    void aModOnlyTheServerNeedsIsLeftOut(@TempDir final Path configDirectory) {
        final ModClassificationService classification = new ModClassificationService(
                Optional.of(configDirectory.resolve(ModClassificationService.OWNER_SIDES_FILE_NAME)));
        assertTrue(classification.saveOwnerSides(Map.of(274259, ModSide.SERVER)).isSuccess());

        final String joinText = new JoinTextService(classification)
                .createJoinText(serverWith(TunnelAddresses.none())).getValue();

        assertFalse(joinText.contains("Carry On"), joinText);
        assertTrue(joinText.contains("Armor Auto Swap"), joinText);
        assertTrue(joinText.endsWith("Address: only from the same network as the server\n"), joinText);
    }

    @Test
    void anOwnProfileIsSentAsAFileAndItsModsAreNotListed(@TempDir final Path instanceDirectory) throws IOException {
        InstanceFixtures.writeOwnProfile(instanceDirectory);
        final ResolvedPack ownPack = new PackResolutionService(
                new ModClassificationService(), minecraftVersion -> OperationResult.success(21))
                .resolvePack(Optional.of(instanceDirectory)).getValue()
                .withServerFiles(ServerFiles.createBuilt("abc", 3));

        final String joinText = new JoinTextService(new ModClassificationService())
                .createJoinText(serverWith(TunnelAddresses.none()).withPack(ownPack)).getValue();

        assertTrue(joinText.contains("Pack: My mix, which I put together. I'll send you its file."), joinText);
        assertFalse(joinText.contains("curseforge.com"), joinText);
        assertFalse(joinText.contains("Big Machines"), joinText);
    }
}
