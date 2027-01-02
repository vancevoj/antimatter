package rip.antimatter.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ZoomLevelTest {
    private static final long MS = 1_000_000;

    @Test
    void theKeyZoomsAtOnce() {
        var z = new ZoomLevel();
        z.frame(true, false, 0);
        assertEquals(17.5, z.fov(70));
        z.wheel(3); // Normal has no wheel
        z.frame(true, false, 16 * MS);
        assertEquals(17.5, z.fov(70));
    }

    @Test
    void theWheelMovesItSmoothlyAndItStays() {
        var z = new ZoomLevel();
        z.frame(true, true, 0);
        z.wheel(1);
        double before = z.level();
        for (int i = 1; i <= 60; i++) {
            z.frame(true, true, i * 5 * MS);
            assertTrue(z.level() >= before && z.level() <= 4 * ZoomLevel.STEP + 1e-9);
            before = z.level();
        }
        assertEquals(4 * ZoomLevel.STEP, z.level(), 1e-9);
        z.frame(false, true, 400 * MS);
        z.frame(true, true, 500 * MS);
        assertEquals(4 * ZoomLevel.STEP, z.level(), 1e-9);
    }

    @Test
    void itHasEnds() {
        var z = new ZoomLevel();
        for (int i = 0; i < 100; i++) z.wheel(5);
        z.frame(true, true, 0);
        assertEquals(ZoomLevel.MOST, z.level());
        for (int i = 0; i < 100; i++) z.wheel(-5);
        z.frame(false, true, MS);
        assertEquals(ZoomLevel.LEAST, z.level());
    }
}
