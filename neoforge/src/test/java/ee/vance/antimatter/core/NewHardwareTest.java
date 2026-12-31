package ee.vance.antimatter.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** New hardware changes what the defaults are, never what is set. */
class NewHardwareTest {
    /** What a computer decided stays for good, so it must not come from a test before, nor stay for one after. */
    @BeforeEach
    @AfterEach
    void forget() {
        for (Feature f : new Feature[]{Feature.DISTANT_LAND, Feature.CAPE_PHYSICS}) Config.FILE_VALUES.remove(Config.DECIDED + f.id);
    }

    @Test
    void theFirstStartDecidesUntilThePlayerAsks() {
        Feature land = Feature.DISTANT_LAND, cape = Feature.CAPE_PHYSICS;
        assertFalse(Config.decided(land, false, false)); // the graphics card is not known yet: nothing is written down
        assertTrue(Config.decided(land, true, true)); // first start, a good card
        assertTrue(Config.decided(land, false, true)); // a weaker one is put in: it stays on
        assertTrue(Config.decided(land, false, false));
        assertFalse(Config.decided(cape, false, true)); // the other way round: a weak computer
        assertFalse(Config.decided(cape, true, true)); // gets a better card, and nothing turns on by itself
    }
}
