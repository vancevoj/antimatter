package ee.vance.antimatter.early;

import ee.vance.antimatter.early.DeviceTable.Tier;
import ee.vance.antimatter.early.HardwareDefaults.GpuClass;
import ee.vance.antimatter.early.HardwareDefaults.GpuKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DeviceTableTest {
    private static final long GIB = 1L << 30, MIB = 1L << 20;

    @Test
    void tiersFollowTheAdapterAndTheMachine() {
        // RTX 4060 desktop: 8188 MiB, 24 threads, 31204 MiB RAM, 4 GiB heap
        assertEquals(Tier.DISCRETE_HIGH, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, 8188 * 1024L, 24, 31204 * MIB, 4 * GIB));
        // the same card in a 14 thread VM also counts
        assertEquals(Tier.DISCRETE_HIGH, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, 8188 * 1024L, 14, 31204 * MIB, 4 * GIB));
        assertEquals(Tier.DISCRETE, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, 4096 * 1024L, 12, 16 * GIB, 4 * GIB));
        assertEquals(Tier.DISCRETE, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, -1, 16, 32 * GIB, 4 * GIB));
        assertEquals(Tier.DISCRETE, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, 12 * GIB / 1024, 24, 64 * GIB, 2 * GIB));
        assertEquals(Tier.IGPU_MID, DeviceTable.tier(GpuKind.INTEGRATED, GpuClass.IGPU_MID, -1, 16, 16 * GIB, 4 * GIB));
        assertEquals(Tier.IGPU_LOW, DeviceTable.tier(GpuKind.INTEGRATED, GpuClass.IGPU_LOW, -1, 8, 8 * GIB, 2 * GIB));
        assertEquals(Tier.UNKNOWN, DeviceTable.tier(GpuKind.SOFTWARE, GpuClass.NONE, -1, 8, 8 * GIB, 2 * GIB));
        assertNull(DeviceTable.of(GpuKind.UNKNOWN, GpuClass.NONE, -1, 8, 8 * GIB, 2 * GIB));
    }

    @Test
    void tableOrderAndLimits() {
        DeviceTable[] rows = {DeviceTable.DISCRETE_HIGH_TABLE, DeviceTable.DISCRETE_TABLE, DeviceTable.IGPU_HIGH_TABLE,
                DeviceTable.DISCRETE_LOW_TABLE, DeviceTable.IGPU_MID_TABLE, DeviceTable.IGPU_LOW_TABLE};
        for (int i = 1; i < rows.length; i++) {
            assertTrue(rows[i].renderDistance() <= rows[i - 1].renderDistance());
            assertTrue(rows[i].simulationDistance() <= rows[i - 1].simulationDistance());
        }
        for (DeviceTable t : rows) {
            assertTrue(t.renderDistance() >= 2 && t.renderDistance() <= 16, t.toString());
            assertTrue(t.simulationDistance() >= 5 && t.simulationDistance() <= 16, t.toString());
            assertTrue(t.graphics() == DeviceTable.FAST || t.graphics() == DeviceTable.FANCY, "never Fabulous");
            assertTrue(t.entityDistance() >= 50 && t.entityDistance() <= 500);
            assertTrue(t.mipmapLevels() >= 0 && t.mipmapLevels() <= 4);
            assertTrue(t.biomeBlend() >= 0 && t.biomeBlend() <= 7);
        }
        // a small heap or a small CPU shortens the distances
        DeviceTable small = DeviceTable.of(GpuKind.DISCRETE, GpuClass.NONE, 4096 * 1024L, 8, 16 * GIB, 2560 * MIB);
        assertEquals(10, small.renderDistance());
        DeviceTable tiny = DeviceTable.of(GpuKind.DISCRETE, GpuClass.NONE, 4096 * 1024L, 4, 8 * GIB, 1536 * MIB);
        assertEquals(8, tiny.renderDistance());
        assertEquals(6, tiny.simulationDistance());
        assertSame(DeviceTable.IGPU_MID_TABLE, DeviceTable.of(GpuKind.INTEGRATED, GpuClass.IGPU_MID, -1, 16, 32 * GIB, 4 * GIB));
    }

    @Test
    void frameRateIsUnlimitedWithVsyncOff() {
        assertEquals(260, DeviceTable.framerateLimit());
        assertEquals(DeviceTable.UNLIMITED_FPS, DeviceTable.framerateLimit());
        assertFalse(DeviceTable.vsync());
    }

    @Test
    void describeNamesEverySetting() {
        String d = DeviceTable.IGPU_MID_TABLE.describe();
        assertTrue(d.startsWith("render distance 8, simulation distance 6, graphics Fast"), d);
        assertTrue(d.contains("biome blend 3x3"), d);
        assertTrue(DeviceTable.IGPU_LOW_TABLE.describe().contains("biome blend Off"));
        assertFalse(d.contains("\u2013") || d.contains("\u2014"));
    }

    /** No default beyond render distance 12 and simulation distance 10, whatever the computer. */
    @Test
    void noDefaultGoesBeyondTwelveAndTen() {
        int rows = 0;
        for (GpuKind kind : GpuKind.values()) for (GpuClass cls : GpuClass.values()) for (String renderer : new String[]{null, "NVIDIA GeForce RTX 5090/PCIe/SSE2", "AMD Radeon RX 9070 XT", "NVIDIA GeForce GT 1030/PCIe/SSE2", "Mesa Intel(R) Graphics (MTL)"}) {
            for (long vram : new long[]{-1, 2L << 20, 8L << 20, 32L << 20}) for (int threads : new int[]{0, 2, 4, 6, 8, 16, 64}) for (long ram : new long[]{-1, 8 * GIB, 16 * GIB, 256 * GIB}) for (long heap : new long[]{-1, GIB, 2560 * MIB, 4 * GIB, 64 * GIB}) {
                DeviceTable t = DeviceTable.of(kind, cls, renderer, vram, threads, ram, heap);
                if (t == null) continue;
                rows++;
                assertTrue(t.renderDistance() <= 12 && t.simulationDistance() <= 10 && t.simulationDistance() <= t.renderDistance() && t.simulationDistance() >= 5, t.toString());
            }
        }
        assertTrue(rows > 10_000);
        DeviceTable more = new DeviceTable(Tier.DISCRETE_HIGH, 32, 32, DeviceTable.FANCY, DeviceTable.CLOUDS_FANCY, DeviceTable.PARTICLES_ALL, 100, 4, 2);
        assertEquals(12, more.renderDistance(), "whoever makes a row");
        assertEquals(10, more.simulationDistance());
    }
}
