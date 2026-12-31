package ee.vance.antimatter.scale;

import ee.vance.antimatter.api.ShaderBridge;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShadowQualityTest {
    private static final int[] MID = {50, 64};

    @Test
    void autoUsesTheMeasurementThenTheTable() {
        assertEquals(new ShaderBridge.ShadowQuality("auto", 50, 64, "mid"), ShadowQuality.resolve(false, "auto", null, MID, "mid"));
        ShaderBridge.ShadowQuality m = ShadowQuality.resolve(false, "auto", new int[]{75, 0}, MID, "mid");
        assertEquals(75, m.resolution());
        assertEquals(0, m.distance());
        assertEquals("measured by the Benchmark", m.reason());
        assertTrue(ShadowQuality.resolve(false, "auto", null, new int[]{100, 0}, "discrete").packValues());
    }

    @Test
    void playerChoiceThenSafeModeWin() {
        assertTrue(ShadowQuality.resolve(false, "off", new int[]{50, 48}, MID, "mid").packValues());
        ShaderBridge.ShadowQuality p = ShadowQuality.resolve(false, "75", null, MID, "mid");
        assertEquals(75, p.resolution());
        assertEquals(96, p.distance());
        assertTrue(ShadowQuality.resolve(true, "50", null, MID, "mid").packValues());
    }
}
