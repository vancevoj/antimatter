package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** terrain.farTerrain: far distance, the band around it, the swaps the render thread asks for, and the switches. */
class FarZoneTest {
    @Test
    void farDistanceIsTwoThirdsOfTheRenderDistanceAtLeastSix() {
        assertEquals(8, FarZone.from(0, 12));
        assertEquals(6, FarZone.from(0, 8));
        assertEquals(11, FarZone.from(0, 16));
        assertEquals(21, FarZone.from(0, 32));
        // nothing would be far: off
        assertEquals(0, FarZone.from(0, 6));
        assertEquals(0, FarZone.from(0, 4));
        assertEquals(0, FarZone.from(12, 12));
        assertEquals(5, FarZone.from(5, 12));
    }

    @Test
    void distanceIsHorizontalFromTheSectionCentre() {
        assertEquals(0.0, FarZone.distance(8, 8, 0, 0), 1e-9);
        assertEquals(1.0, FarZone.distance(8, 8, 1, 0), 1e-9);
        assertEquals(8.0, FarZone.distance(8 + 128, 8, 0, 0), 1e-9);
        assertEquals(5.0, FarZone.distance(8, 8, -3, 4), 1e-9);
    }

    @Test
    void bandKeepsTheLastStateNearTheLine() {
        double d = 8;
        // first build: the line itself
        assertFalse(FarZone.far(-1, 7.9, d));
        assertTrue(FarZone.far(-1, 8.0, d));
        // far stays far inside the band, turns full below it
        assertTrue(FarZone.far(1, 7.6, d));
        assertFalse(FarZone.far(1, 7.4, d));
        // full stays full inside the band, turns far beyond it
        assertFalse(FarZone.far(0, 8.4, d));
        assertTrue(FarZone.far(0, 8.6, d));
        // off: nothing is far
        assertFalse(FarZone.far(1, 20, 0));
    }

    @Test
    void newSectionsBeyondTheLineStartFar() {
        double d = 8;
        // never built here: far from the line on, without the band
        assertEquals(-1, FarZone.previous(false, false));
        assertTrue(FarZone.far(FarZone.previous(false, false), 8.2, d));
        assertFalse(FarZone.far(FarZone.previous(false, false), 7.8, d));
        // known full inside the band stays full, known far stays far
        assertEquals(0, FarZone.previous(false, true));
        assertFalse(FarZone.far(FarZone.previous(false, true), 8.2, d));
        assertEquals(1, FarZone.previous(true, false));
        assertTrue(FarZone.far(FarZone.previous(true, false), 7.8, d));
        // and a section built far on its first build asks for no swap
        assertEquals(0, FarZone.swap(true, 8.2, d));
    }

    @Test
    void modeAutoFollowsTheGraphicsClass() {
        var none = ee.vance.antimatter.early.HardwareDefaults.GpuClass.NONE;
        var mid = ee.vance.antimatter.early.HardwareDefaults.GpuClass.IGPU_MID;
        var low = ee.vance.antimatter.early.HardwareDefaults.GpuClass.IGPU_LOW;
        assertTrue(ee.vance.antimatter.early.HardwareDefaults.farSimplified("auto", mid));
        assertTrue(ee.vance.antimatter.early.HardwareDefaults.farSimplified("auto", low));
        assertFalse(ee.vance.antimatter.early.HardwareDefaults.farSimplified("auto", none));
        assertFalse(ee.vance.antimatter.early.HardwareDefaults.farSimplified("full", mid));
        assertTrue(ee.vance.antimatter.early.HardwareDefaults.farSimplified("simplified", none));
        assertFalse(ee.vance.antimatter.early.HardwareDefaults.farSimplified(null, none));
        assertTrue(ee.vance.antimatter.early.HardwareDefaults.farSimplified("unknown", low));
    }

    @Test
    void swapsAgreeWithTheBuildDecision() {
        Random r = new Random(20261215);
        for (int i = 0; i < 100_000; i++) {
            double d = r.nextBoolean() ? 0 : 6 + r.nextInt(10);
            double dist = r.nextDouble() * 24;
            boolean builtFar = r.nextBoolean();
            int swap = FarZone.swap(builtFar, dist, d);
            boolean next = FarZone.far(builtFar ? 1 : 0, dist, d);
            // a swap is asked for exactly when a rebuild now would change the kind of mesh
            assertEquals(next != builtFar, swap != 0, "d " + d + " dist " + dist + " far " + builtFar);
            if (swap == 1) assertTrue(builtFar && !next);
            if (swap == 2) assertTrue(!builtFar && next);
            // and the rebuilt section is stable: a second pass asks for nothing
            assertEquals(0, FarZone.swap(next, dist, d));
        }
    }

    @Test
    void hoveringOnTheLineNeverFlips() {
        double d = 8;
        boolean far = FarZone.far(-1, 8.0, d);
        for (double dist = 7.55; dist <= 8.45; dist += 0.01) {
            assertEquals(0, FarZone.swap(far, dist, d));
            assertEquals(far, FarZone.far(far ? 1 : 0, dist, d));
        }
    }
}
