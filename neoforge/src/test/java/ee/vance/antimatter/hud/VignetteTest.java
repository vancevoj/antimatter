package ee.vance.antimatter.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VignetteTest {
    /** Vanilla's Gui.updateVignetteBrightness in full light: b += (0 - b) * 0.01F every tick. */
    private static float settle(int ticks) {
        float b = 1.0f;
        for (int i = 0; i < ticks; i++) b += (0.0f - b) * 0.01F;
        return b;
    }

    @Test
    void vanillaBrightnessSticksAtASubnormalAndNeverReachesZero() {
        float b = settle(20_000);
        assertNotEquals(0.0f, b);
        assertTrue(b > 0 && b < Float.MIN_NORMAL, "stuck value " + b);
        assertEquals(b, settle(40_000));
        assertFalse(Vignette.dark(b, false), "the old rule never fires");
        assertTrue(Vignette.dark(b, true));
    }

    @Test
    void anySubnormalLeavesTheBlendAndTheUnormValueUnchanged() {
        for (float c : new float[]{Float.MIN_VALUE, 7.0E-44f, Math.nextDown(Float.MIN_NORMAL)}) {
            assertTrue(Vignette.dark(c, true));
            assertTrue(Vignette.dark(-c, true));
            // texture value at most 1: the product stays below MIN_NORMAL
            for (float tex : new float[]{0f, 0.5f, 1f}) {
                float p = tex * c;
                assertEquals(1.0f, 1.0f - p);
                assertEquals(0, Math.round(p * 255f));
                for (int dst = 0; dst < 256; dst++) {
                    float d = dst / 255f;
                    assertEquals(dst, Math.round(d * (1.0f - p) * 255f));
                }
            }
        }
    }

    @Test
    void normalValuesAndNaNStillDraw() {
        assertFalse(Vignette.dark(Float.MIN_NORMAL, true));
        assertFalse(Vignette.dark(1e-30f, true));
        assertFalse(Vignette.dark(Float.NaN, true));
        assertFalse(Vignette.dark(Float.NaN, false));
        assertTrue(Vignette.dark(0.0f, true));
        assertTrue(Vignette.dark(-0.0f, false));
        assertTrue(Vignette.dark(0.0f, false));
    }
}
