package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** ShadowDraw finds a section's origin from its region key and slot: the decode must invert Region.key and Region.slot. */
class RegionOriginTest {
    @Test
    void originsComeBackFromKeyAndSlot() {
        Random r = new Random(7);
        for (int i = 0; i < 200_000; i++) {
            // section coordinates across the whole world (30 million blocks) and every build height
            int sx = r.nextInt(3_750_000) - 1_875_000;
            int sz = r.nextInt(3_750_000) - 1_875_000;
            int sy = r.nextInt(64) - 32;
            if (i < 8) {
                sx = (i & 1) == 0 ? -1 : 0;
                sz = (i & 2) == 0 ? -1 : 0;
                sy = (i & 4) == 0 ? -1 : 0;
            }
            Region g = new Region(Region.key(sx, sy, sz));
            int slot = Region.slot(sx, sy, sz);
            assertEquals(sx << 4, g.originX(slot), "x of " + sx + "," + sy + "," + sz);
            assertEquals(sy << 4, g.originY(slot), "y of " + sx + "," + sy + "," + sz);
            assertEquals(sz << 4, g.originZ(slot), "z of " + sx + "," + sy + "," + sz);
        }
    }
}
