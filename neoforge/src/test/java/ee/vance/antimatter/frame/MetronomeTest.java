package ee.vance.antimatter.frame;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetronomeTest {
    @Test
    void onlyUncappedOrdinaryFramesCanSkipYield() {
        Metronome.beginFrame();
        assertFalse(Metronome.keepYield(260, false, false));
        assertTrue(Metronome.keepYield(259, false, false));
        assertTrue(Metronome.keepYield(60, false, false));
        assertTrue(Metronome.keepYield(260, true, false));
        assertTrue(Metronome.keepYield(260, false, true));
    }
}
