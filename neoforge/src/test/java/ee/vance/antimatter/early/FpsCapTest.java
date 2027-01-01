package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FpsCapTest {
    @Test
    void everyPlaceOfTheSliderIsALimitOfItsOwnAndTheLastIsUnlimited() {
        int before = 0;
        for (int i = 1; i < FpsCap.steps(); i++) {
            int v = FpsCap.value(i);
            assertTrue(v > before && FpsCap.limits(v), "place " + i + ": " + v);
            assertEquals(i, FpsCap.step(v));
            before = v;
        }
        assertEquals(FpsCap.MOST, before);
        assertEquals(FpsCap.LEAST, FpsCap.value(1));
        assertEquals(260, FpsCap.value(FpsCap.steps()));
        assertEquals(FpsCap.steps(), FpsCap.step(260));
        assertFalse(FpsCap.limits(260));
    }

    /** All limits the game itself has are still there, and one that was written into the file by hand finds a place. */
    @Test
    void theGamesOwnLimitsAreStillThere() {
        for (int v = 10; v < 260; v += 10) assertEquals(v, FpsCap.value(FpsCap.step(v)));
        for (int v = 1; v <= 1200; v++) if (v != 260) assertTrue(Math.abs(FpsCap.value(FpsCap.step(v)) - v) < (v > 1000 ? 201 : v > 500 ? 25 : v > 260 && v < 270 ? 20 : 11), "" + v);
    }

    @Test
    void theMenuBeforeTheGameHasTheSameSlider() {
        NavOptions.Slide s = (NavOptions.Slide) NavOptions.video(4).stream().filter(o -> o.key.equals("maxFps")).findFirst().orElseThrow();
        for (int i = 1; i <= FpsCap.steps(); i++) {
            String v = Integer.toString(FpsCap.value(i));
            assertEquals(v, s.fromSlider(s.toSlider(v)));
        }
        assertEquals("260", s.fromSlider(1));
        assertEquals("10", s.fromSlider(0));
    }
}
