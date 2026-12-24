package io.github.lrobles917.servercraft.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.settings.WorldType;
import org.junit.jupiter.api.Test;

/**
 * {@link BuiltInPackSource}: the checked-in 4.0.3 pack, which is what a
 * friend's machine hosts from. Its IDs are the spike's verified values.
 */
class BuiltInPackSourceTest {

    @Test
    void thePackCarriesTheVerified403Values() {
        final OperationResult<PackDefinition> packResult = new BuiltInPackSource().loadPackDefinition();

        assertTrue(packResult.isSuccess());
        final PackDefinition pack = packResult.getValue();
        assertEquals(1503412, pack.packProjectId());
        assertEquals(10203019, pack.packFileId());
        assertEquals(10203038, pack.serverFiles().fileId());
        assertEquals("Vault Hunters Third Edition Remastered", pack.packName());
        assertEquals("4.0.3", pack.packVersion());
        assertEquals("1.18.2", pack.minecraftVersion());
        assertEquals(ModLoader.FORGE, pack.modLoader());
        assertEquals("40.3.11", pack.modLoaderVersion());
        assertEquals(17, pack.javaVersion());
        assertTrue(pack.hasVoiceChat());
    }

    @Test
    void theBothSidesModsAreCarryOnAndArmorAutoSwapByNumericId() {
        final PackDefinition pack = BuiltInPackSource.getPackDefinition();

        assertEquals(
                List.of(
                        new ModReference(274259, 5141758, "Carry On"),
                        new ModReference(1023364, 5766975, "Armor Auto Swap")),
                pack.bothSidesMods());
    }

    @Test
    void skyVaultsIsOfferedFirstThenTheUsualWorldTypes() {
        assertEquals(
                List.of(WorldType.SKY_VAULTS, WorldType.NORMAL, WorldType.FLAT,
                        WorldType.LARGE_BIOMES, WorldType.AMPLIFIED),
                BuiltInPackSource.getPackDefinition().getOfferedWorldTypes());
    }
}
