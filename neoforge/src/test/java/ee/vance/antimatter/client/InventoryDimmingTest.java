package ee.vance.antimatter.client;

import ee.vance.antimatter.core.Config;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InventoryDimmingTest {
    @Test
    void shadePreservesEachGradientColorAndIsMonotone() {
        for (int a = 0; a <= 255; a++) {
            int rgb = 0x10abed;
            int color = a << 24 | rgb;
            assertEquals(rgb, InventoryDimming.shade(color, 0));
            assertEquals(color, InventoryDimming.shade(color, 50));
            assertEquals(0xff000000 | rgb, InventoryDimming.shade(color, 100));
            int previous = 0;
            for (int level = 0; level <= 100; level++) {
                int value = InventoryDimming.shade(color, level);
                assertEquals(rgb, value & 0xffffff);
                assertTrue((value >>> 24) >= previous);
                previous = value >>> 24;
            }
        }
    }

    @Test
    void startsAtCenterAndDoesNotChangeBlur() {
        int blur = Config.inventoryBlur;
        int before = Config.inventoryDimming;
        assertEquals(50, InventoryDimming.option().get());
        assertTrue(Config.tuning().stream().noneMatch(t -> t.key().equals(Config.INVENTORY_DIMMING_KEY)));
        try {
            Config.setInventoryDimming(-7);
            assertEquals(0, InventoryDimming.option().get());
            Config.setInventoryDimming(105);
            assertEquals(100, InventoryDimming.option().get());
            Config.setInventoryDimming(24);
            assertEquals(24, InventoryDimming.option().get());
            assertEquals(blur, Config.inventoryBlur);
        } finally {
            Config.setInventoryDimming(before);
        }
    }
}
