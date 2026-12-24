package io.github.lrobles917.servercraft.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;

import org.junit.jupiter.api.Test;

/**
 * {@link WorldType}: the names the server understands. Checked against real servers on
 * 1.16.5, 1.18.2, 1.19.2 and 1.21.1 (#40): with a name it doesn't know the server starts
 * anyway and makes a normal world.
 */
class WorldTypeTest {

    @Test
    void minecraft119RenamedNormalAndLargeBiomes() {
        for (final String oldVersion : new String[] {"1.7.10", "1.16.5", "1.18", "1.18.2"}) {
            assertEquals("largeBiomes", WorldType.LARGE_BIOMES.getLevelTypeFor(oldVersion), oldVersion);
            assertEquals("default", WorldType.NORMAL.getLevelTypeFor(oldVersion), oldVersion);
        }
        for (final String newVersion : new String[] {"1.19", "1.19.2", "1.21.1", "26.4.1", "26w14a"}) {
            assertEquals("minecraft:large_biomes", WorldType.LARGE_BIOMES.getLevelTypeFor(newVersion), newVersion);
            assertEquals("minecraft:normal", WorldType.NORMAL.getLevelTypeFor(newVersion), newVersion);
        }
    }

    @Test
    void theOtherTypesHaveOneNameOnEveryVersion() {
        for (final String minecraftVersion : new String[] {"1.18.2", "1.21.1"}) {
            assertEquals("the_vault:sky_vaults", WorldType.SKY_VAULTS.getLevelTypeFor(minecraftVersion));
            assertEquals("flat", WorldType.FLAT.getLevelTypeFor(minecraftVersion));
            assertEquals("amplified", WorldType.AMPLIFIED.getLevelTypeFor(minecraftVersion));
        }
    }

    @Test
    void aTypedIdIsUsedAsItIs() {
        final WorldType typedType = WorldType.parse("some_mod:some_type").orElseThrow();

        assertEquals("some_mod:some_type", typedType.settingsName());
        assertEquals("some_mod:some_type", typedType.getLevelTypeFor("1.21.1"));
    }

    @Test
    void textThatIsNeitherAKnownWordNorAnIdIsRefused() {
        for (final String badText : new String[] {"", "flatland", "Terralith:Overworld", "a: b", "a:b\nEULA: x"}) {
            assertEquals(Optional.empty(), WorldType.parse(badText), badText);
        }
    }
}
