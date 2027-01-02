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
    void withScrollOnlyTheWheelZooms() {
        var z = new ZoomLevel();
        z.frame(true, true, 0);
        assertEquals(70, z.fov(70), "the key alone changes nothing");
        z.wheel(1);
        double before = z.level();
        for (int i = 1; i <= 60; i++) {
            z.frame(true, true, i * 5 * MS);
            assertTrue(z.level() >= before && z.level() <= ZoomLevel.STEP + 1e-9);
            before = z.level();
        }
        assertEquals(ZoomLevel.STEP, z.level(), 1e-9);
        z.frame(false, true, 400 * MS);
        z.frame(true, true, 500 * MS);
        assertEquals(1, z.level(), 1e-9, "every time it begins without a zoom");
    }

    @Test
    void itHasEnds() {
        var z = new ZoomLevel();
        z.frame(true, true, 0);
        for (int i = 0; i < 100; i++) z.wheel(5);
        z.frame(true, true, 2000 * MS);
        z.frame(true, true, 4000 * MS);
        assertEquals(ZoomLevel.MOST, z.level(), 1e-6);
        for (int i = 0; i < 100; i++) z.wheel(-5);
        z.frame(true, true, 6000 * MS);
        z.frame(true, true, 8000 * MS);
        assertEquals(ZoomLevel.LEAST, z.level(), 1e-6);
    }
}
