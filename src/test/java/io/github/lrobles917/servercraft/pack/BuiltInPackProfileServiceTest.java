package io.github.lrobles917.servercraft.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;

/**
 * {@link BuiltInPackProfileService}: the checked-in 4.0.3 profile, which is what a
 * friend's machine hosts from. Its IDs are the spike's verified values.
 */
class BuiltInPackProfileServiceTest {

    @Test
    void theProfileCarriesTheVerified403Values() {
        final OperationResult<PackProfile> profileResult = new BuiltInPackProfileService().getPackProfile();

        assertTrue(profileResult.isSuccess());
        final PackProfile profile = profileResult.getValue();
        assertEquals(1503412, profile.packProjectId());
        assertEquals(10203019, profile.packFileId());
        assertEquals(10203038, profile.serverFilesFileId());
        assertEquals("Vault Hunters Third Edition Remastered", profile.packName());
        assertEquals("4.0.3", profile.packVersion());
        assertEquals("1.18.2", profile.minecraftVersion());
        assertEquals("40.3.11", profile.forgeVersion());
    }

    @Test
    void theBothSidesModsAreCarryOnAndArmorAutoSwapByNumericId() {
        final PackProfile profile = new BuiltInPackProfileService().getPackProfile().getValue();

        assertEquals(
                List.of(
                        new ModReference(274259, 5141758, "Carry On"),
                        new ModReference(1023364, 5766975, "Armor Auto Swap")),
                profile.bothSidesMods());
    }
}
