package ee.vance.antimatter.client;

import ee.vance.antimatter.core.Config;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InventoryBlurTest {
    @Test
    void sliderDefaultsOffAndUsesTheMenuRange() {
        assertEquals("inventory.blur", InventoryBlur.KEY);
        assertEquals(0, Config.inventoryBlur);
        var option = InventoryBlur.option();
        assertEquals(0, option.get());
        for (int radius = -1; radius <= 11; radius++) {
            assertEquals(radius >= 0 && radius <= 10, option.values().validateValue(radius).isPresent());
        }
        assertTrue(Config.tuning().stream().noneMatch(t -> t.key().equals(InventoryBlur.KEY)));
    }

    @Test
    void liveChangesAreBoundedAndRespectSessionOverrides() {
        String key = "antimatter." + InventoryBlur.KEY;
        int before = Config.inventoryBlur;
        String override = System.getProperty(key);
        try {
            System.clearProperty(key);
            Config.setInventoryBlur(18);
            assertEquals(10, InventoryBlur.option().get());
            Config.setInventoryBlur(-2);
            assertEquals(0, InventoryBlur.option().get());
            Config.setInventoryBlur(6);
            System.setProperty(key, "6");
            Config.setInventoryBlur(1);
            assertEquals(6, InventoryBlur.option().get());
        } finally {
            System.clearProperty(key);
            Config.setInventoryBlur(before);
            if (override != null) System.setProperty(key, override);
        }
    }

    @Test
    void onePassPerFrameAndFailureStaysLocal() {
        var frame = new InventoryBlur.Frame();
        assertTrue(frame.claim(0));
        assertTrue(frame.claim(0), "Rendering still works if the frame timeline is off");
        assertTrue(frame.claim(411));
        assertFalse(frame.claim(411), "A menu pass already blurred the background");
        assertTrue(frame.claim(412));
        frame.disable();
        assertFalse(frame.claim(413));
        assertFalse(frame.claim(0));
    }
}
