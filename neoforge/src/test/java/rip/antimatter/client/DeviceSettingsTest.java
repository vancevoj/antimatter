package rip.antimatter.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DeviceSettingsTest {
    @Test
    void firstStartRunsOncePerInstance() {
        assertTrue(DeviceSettings.wanted("pending", false));
        assertFalse(DeviceSettings.wanted("done", false));
        assertFalse(DeviceSettings.wanted("false", false), "-Dantimatter.firstBoot=false");
        assertFalse(DeviceSettings.wanted("pending", true), "safe mode");
    }

    @Test
    void earlyMenuRenderChoicesKeepTheAntimatterRenderSettings() {
        assertFalse(DeviceSettings.touchesRecommended(java.util.Set.of("renderDistance", "maxFps")));
        assertTrue(DeviceSettings.touchesRecommended(java.util.Set.of(rip.antimatter.early.HardwareDefaults.SHARPEN_KEY)));
        assertTrue(DeviceSettings.touchesRecommended(java.util.Set.of(rip.antimatter.early.HardwareDefaults.SHADOW_KEY)));
        assertTrue(DeviceSettings.touchesRecommended(java.util.Set.of(rip.antimatter.early.HardwareDefaults.FAST_KEY)));
        assertTrue(DeviceSettings.touchesRecommended(java.util.Set.of(rip.antimatter.early.HardwareDefaults.FAR_TERRAIN_MODE_KEY)));
        assertTrue(DeviceSettings.touchesRecommended(java.util.Set.of(rip.antimatter.core.Feature.FAR_TERRAIN.id)));
    }
}
