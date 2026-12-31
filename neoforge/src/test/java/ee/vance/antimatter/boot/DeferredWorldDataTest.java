package ee.vance.antimatter.boot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeferredWorldDataTest {
    @Test
    void onlyTheDataOfModsWaitsForTheBackgroundLoad() {
        for (String own : new String[]{"minecraft", "neoforge", "antimatter", "antimatter_shaders", "fabric-resource-loader-v0"}) {
            assertFalse(Deferred.ofAMod(own, false), own);
        }
        assertTrue(Deferred.ofAMod("cobblemon", false));
        assertTrue(Deferred.ofAMod("?", false), "a class nobody can be found for");
        assertTrue(Deferred.ofAMod("minecraft", true), "a lambda a mod put into a class of the game");
    }
}
