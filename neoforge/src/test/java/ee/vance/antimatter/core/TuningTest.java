package ee.vance.antimatter.core;

import org.junit.jupiter.api.Test;
import ee.vance.antimatter.early.HardwareDefaults;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TuningTest {
    @Test
    void numericInputRequiresAnIntegerWithinTheDeclaredBounds() {
        var t = new Config.Tuning("test", "", "10", 5, 20, List.of());
        assertTrue(t.accepts("5"));
        assertTrue(t.accepts("20"));
        assertFalse(t.accepts("21"));
        assertFalse(t.accepts("4"));
        assertFalse(t.accepts("5.0"));
        assertFalse(t.accepts("9999999999"));
        assertFalse(t.accepts(""));
        assertFalse(t.accepts("-10"));
        var mode = new Config.Tuning("test", "", "off", 0, 0, List.of("on", "off"));
        assertTrue(mode.accepts("off"));
        assertFalse(mode.accepts("0"));
    }

    @Test
    void stagingWritesOnlyTheNextLaunchSetting() {
        Feature f = Feature.TERRAIN_MESHER;
        boolean before = Config.fileValue(f);
        boolean live = f.on();
        try {
            Config.stage(List.of(f), !before);
            assertEquals(!before, Config.fileValue(f));
            assertEquals(live, f.on());
        } finally {
            Config.stage(List.of(f), before);
        }
    }

    @Test
    void automaticSurfacePolicyHonorsTheParentAndManualReuseChoice() {
        long gib = 1L << 30;
        var surface = Feature.TERRAIN_SURFACE;
        var longer = Feature.LONGER_REUSE;
        boolean initial = Config.fileValue(surface);
        boolean live = surface.on();
        try {
            Config.restoreRecommended();
            for (var kind : HardwareDefaults.GpuKind.values()) {
                for (boolean indirect : new boolean[]{true, false}) {
                    var profile = HardwareDefaults.choose(kind, indirect, 8, 16 * gib, 4 * gib);
                    Config.recommend(profile);
                    assertEquals(kind == HardwareDefaults.GpuKind.INTEGRATED && indirect, longer.on());
                    assertTrue(Config.recommended(surface));
                    assertTrue(Config.setFeature(surface, false));
                    Config.stage(List.of(longer), !profile.longerReuse());
                    Config.recommend(profile);
                    assertFalse(surface.on());
                    assertFalse(Config.fileValue(surface));
                    assertEquals(!profile.longerReuse(), longer.on());
                    Config.restoreRecommended();
                    Config.recommend(profile);
                    assertFalse(surface.on());
                    assertEquals(profile.longerReuse(), longer.on());
                }
            }
        } finally {
            Config.setFeature(surface, live);
            Config.stage(List.of(surface), initial);
            Config.restoreRecommended();
            Config.recommend(HardwareDefaults.STANDARD);
        }
    }

    @Test
    void explicitChoicesSurviveAdapterChangesUntilRestore() {
        var shared = new HardwareDefaults(true, true, true, true);
        boolean old = Config.fileValue(Feature.LEAF_CULL);
        try {
            Config.recommend(shared);
            assertTrue(Feature.LONGER_REUSE.on());
            assertFalse(Config.changed(Feature.LONGER_REUSE.id));
            Config.stage(List.of(Feature.LEAF_CULL), !old);
            Config.stage(List.of(Feature.LIMIT_WORKERS), false);
            Config.stage(List.of(Feature.DIRECT_SOLIDS), true);
            assertTrue(Config.hardwareCustomized());
            Config.recommend(HardwareDefaults.STANDARD);
            assertTrue(Feature.DIRECT_SOLIDS.on());
            assertFalse(Feature.LONGER_REUSE.on());
            Config.recommend(shared);
            assertFalse(Feature.LIMIT_WORKERS.on());
            Config.restoreRecommended();
            assertFalse(Config.hardwareCustomized());
            assertTrue(Config.fileValue(Feature.LIMIT_WORKERS));
            assertFalse(Feature.LIMIT_WORKERS.on()); // staged for next launch
            assertEquals(!old, Config.fileValue(Feature.LEAF_CULL));
        } finally {
            Config.stage(List.of(Feature.LEAF_CULL), old);
            Config.restoreRecommended();
            Config.recommend(HardwareDefaults.STANDARD);
        }
    }

    @Test
    void restoreReturnsDistantTerrainToAuto() {
        assertTrue(Feature.FAR_TERRAIN.defaultOn);
        assertEquals(Feature.Tier.T3, Feature.FAR_TERRAIN.tier);
        try {
            Config.set(HardwareDefaults.FAR_TERRAIN_MODE_KEY, "simplified");
            Config.farTerrainMode = "simplified";
            Config.stage(List.of(Feature.FAR_TERRAIN), false);
            assertFalse(Config.fileValue(Feature.FAR_TERRAIN));
            assertTrue(Config.hardwareCustomized());
            Config.restoreRecommended();
            assertFalse(Config.hardwareCustomized());
            assertEquals("auto", Config.farTerrainMode);
            assertTrue(Config.fileValue(Feature.FAR_TERRAIN));
        } finally {
            Config.restoreRecommended();
            Config.recommend(HardwareDefaults.STANDARD);
        }
    }

    /** Distant Land is a matter of its own: what High FPS sets leaves its switch, distance, detail and speed as they are. */
    @Test
    void theRecommendedSettingsDoNotTouchDistantLand() {
        try {
            for (boolean on : new boolean[]{true, false}) {
                Config.stage(List.of(Feature.DISTANT_LAND), on);
                Config.set("land.distance", String.valueOf(Config.landDistance = 256));
                Config.set("land.detail", Config.landDetail = "high");
                Config.set("land.speed", Config.landSpeed = "gentle");
                Config.set(HardwareDefaults.SHADOW_KEY, Config.shadowQualityMode = "50");
                Config.restoreRecommended();
                assertEquals("auto", Config.shadowQualityMode, "it did do its work");
                assertEquals(on, Config.fileValue(Feature.DISTANT_LAND));
                assertEquals(256, Config.landDistance);
                assertEquals("high", Config.landDetail);
                assertEquals("gentle", Config.landSpeed);
            }
        } finally {
            Config.stage(List.of(Feature.DISTANT_LAND), false);
            Config.landDistance = 0;
            Config.landDetail = Config.landSpeed = "auto";
            for (String key : List.of(Feature.DISTANT_LAND.id, "land.distance", "land.detail", "land.speed")) Config.FILE_VALUES.remove(key);
            Config.restoreRecommended();
            Config.recommend(HardwareDefaults.STANDARD);
        }
    }

    /** On no computer does it start by itself; switched on, its own settings are the defaults: they find out themselves what fits. */
    @Test
    void distantLandWaitsForThePlayer() {
        var kind = ee.vance.antimatter.machine.Machine.gpuKind;
        try {
            for (var gpu : HardwareDefaults.GpuKind.values()) {
                ee.vance.antimatter.machine.Machine.gpuKind = gpu;
                Config.recommend(HardwareDefaults.STANDARD);
                Config.restoreRecommended();
                assertFalse(Config.recommended(Feature.DISTANT_LAND), gpu.name());
                assertFalse(Config.fileValue(Feature.DISTANT_LAND), gpu.name());
            }
            assertEquals(0, Config.landDistance);
            assertEquals("auto", Config.landDetail);
            assertEquals("auto", Config.landSpeed);
        } finally {
            ee.vance.antimatter.machine.Machine.gpuKind = kind;
            Config.restoreRecommended();
            Config.recommend(HardwareDefaults.STANDARD);
        }
    }
}
