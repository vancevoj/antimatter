package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DeviceTerrainTest {
    @Test
    void rejectLayoutsOutsideTheComputeContract() {
        int limit = 128 << 20;
        assertTrue(DeviceTerrain.fits(123, 100, 5, 40, 1, 2000, 65536, 492));
        assertTrue(DeviceTerrain.fits(1, 1, 32, 256, 1, 20, 20, 4));
        assertFalse(DeviceTerrain.fits(123, 0, 5, 40, 1, 2000, 65536, 492));
        assertFalse(DeviceTerrain.fits(123, 124, 5, 40, 1, 2000, 65536, 492));
        assertFalse(DeviceTerrain.fits(123, 100, 5, 32, 1, 2000, 65536, 492));
        assertFalse(DeviceTerrain.fits(123, 100, 5, 40, 2, 2000, 65536, 492));
        assertFalse(DeviceTerrain.fits(123, 100, 5, 40, 1, 2001, 65536, 492));
        assertFalse(DeviceTerrain.fits(123, 100, 5, 40, 1, 2000, 1999, 492));
        assertFalse(DeviceTerrain.fits(123, 100, 5, 40, 1, 2000, 65536, 491));
        assertFalse(DeviceTerrain.fits(123, 100, 5, 40, 1, 2000, limit + 1, 492));
        assertFalse(DeviceTerrain.fits(limit / 256 + 1, 1, 32, 256, 1, 20, 20, limit));
        assertFalse(DeviceTerrain.fits(64 * 65535 + 1, 1, 1, 8, 1, 20, 20, limit));
    }
}
