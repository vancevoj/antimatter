package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import static ee.vance.antimatter.early.HardwareDefaults.*;
import static ee.vance.antimatter.early.HardwareDefaults.GpuKind.*;
import static org.junit.jupiter.api.Assertions.*;

class HardwareDefaultsTest {
    private static final long GIB = 1L << 30;

    @Test
    void selectedAdapterMattersMoreThanTheCaseOrCpuBrand() {
        assertEquals(INTEGRATED, classify("Intel", "Mesa Intel(R) Graphics (MTL)"));
        assertEquals(INTEGRATED, classify("Intel", "Intel(R) Arc(TM) Graphics"));
        assertEquals(DISCRETE, classify("Intel", "Intel(R) Arc(TM) A770 Graphics"));
        assertEquals(INTEGRATED, classify("AMD", "AMD Radeon(TM) 760M Graphics"));
        assertEquals(DISCRETE, classify("AMD", "AMD Radeon RX 6800M"));
        assertEquals(DISCRETE, classify("NVIDIA Corporation", "NVIDIA GeForce RTX Laptop GPU"));
        assertEquals(INTEGRATED, classify("Apple", "Apple M2"));
        assertEquals(SOFTWARE, classify("Intel", "llvmpipe"));
        assertEquals(UNKNOWN, classify(null, null));
        assertEquals(UNKNOWN, classify("unrecognized", "new renderer"));
    }

    @Test
    void textureBudgetTracksResolutionAndMemoryOnTheActiveAdapter() {
        assertEquals(3, surfaceLayers(INTEGRATED, -1, 30*GIB, 4*GIB, 1600, 900));
        assertEquals(3, surfaceLayers(DISCRETE, 8*GIB/1024, 16*GIB, 4*GIB, 2560, 1440));
        assertEquals(2, surfaceLayers(DISCRETE, 2*GIB/1024, 16*GIB, 4*GIB, 2560, 1440));
        assertEquals(1, surfaceLayers(DISCRETE, GIB/1024, 16*GIB, 4*GIB, 2560, 1440));
        assertEquals(2, surfaceLayers(INTEGRATED, 8*GIB/1024, 8*GIB, 6*GIB, 1600, 900));
        assertEquals(2, surfaceLayers(INTEGRATED, -1, 8*GIB, 6*GIB, 1920, 1080));
        assertEquals(1, surfaceLayers(INTEGRATED, -1, 8*GIB, 6*GIB, 1920, 1200));
        assertEquals(1, surfaceLayers(INTEGRATED, -1, 8*GIB, 8*GIB, 1600, 900));
        assertEquals(1, surfaceLayers(DISCRETE, -1, -1, 4*GIB, 1600, 900));
        assertEquals(1, surfaceLayers(DISCRETE, 8*GIB/1024, 16*GIB, 4*GIB, 3840, 2160));
        for (var kind : new GpuKind[]{UNKNOWN, SOFTWARE})
            assertEquals(1, surfaceLayers(kind, 8*GIB/1024, 32*GIB, 4*GIB, 1600, 900));
    }

    @Test
    void picksSettingsIndependently() {
        assertEquals(new HardwareDefaults(true, true, true, true), choose(INTEGRATED, true, 14, 30*GIB, 4*GIB));
        assertEquals(new HardwareDefaults(true, true, false, false), choose(INTEGRATED, true, 4, 6*GIB, 4*GIB));
        assertFalse(choose(INTEGRATED, true, 5, 6*GIB, 4*GIB).limitWorkers());
        assertFalse(choose(DISCRETE, true, 6, 16*GIB, 4*GIB).limitWorkers());
        assertEquals(new HardwareDefaults(true, false, false, true), choose(INTEGRATED, false, 8, 12*GIB, 4*GIB));
        assertEquals(new HardwareDefaults(true, true, false, false), choose(INTEGRATED, true, 6, 12*GIB, 8*GIB));
        assertFalse(choose(INTEGRATED, true, 12, -1, 4*GIB).heapRoom());
        assertEquals(new HardwareDefaults(true, false, false, true), choose(DISCRETE, true, 14, 30*GIB, 4*GIB));
        assertEquals(new HardwareDefaults(true, false, false, true), choose(DISCRETE, true, 4, 30*GIB, 4*GIB));
        assertEquals(2, workerLimit(2));
        assertEquals(2, workerLimit(4));
        assertEquals(4, workerLimit(6));
        assertEquals(4, workerLimit(14));
        assertEquals(8, workerLimit(32));
        for (var kind : new GpuKind[]{UNKNOWN, SOFTWARE})
            assertEquals(STANDARD, choose(kind, true, 14, -1, 4*GIB));
    }

    @Test
    void autoTablesFollowTheGpuClass() {
        // measured on Meteor Lake: 50% beats 66% for shader packs on a normal display
        assertArrayEquals(new int[]{PLAIN_MID_PERCENT, 50}, autoScale(GpuClass.IGPU_MID, 1600L * 900 + 1));
        assertArrayEquals(new int[]{PLAIN_MID_PERCENT, 50}, autoScale(GpuClass.IGPU_MID, 0));
        assertArrayEquals(new int[]{PLAIN_MID_PERCENT, 50}, autoScale(GpuClass.IGPU_MID, 3840L * 2160));
        assertArrayEquals(new int[]{100, 75}, autoScale(GpuClass.IGPU_MID, 1280L * 720));
        assertArrayEquals(new int[]{100, 100}, autoScale(GpuClass.NONE, 1920L * 1080));
        // plain rendering on the mid class starts at 75% on normal and large displays (real play at native resolution)
        assertEquals(75, PLAIN_MID_PERCENT);
        assertArrayEquals(new int[]{PLAIN_LOW_PERCENT, 50}, autoScale(GpuClass.IGPU_LOW, 1920L * 1080));
        assertArrayEquals(new int[]{PLAIN_LOW_LARGE_PERCENT, 50}, autoScale(GpuClass.IGPU_LOW, 3840L * 2160));
        assertTrue(PLAIN_LOW_LARGE_PERCENT <= PLAIN_LOW_PERCENT);
        // an older integrated part never renders at a higher scale than the mid class
        assertTrue(PLAIN_LOW_PERCENT <= PLAIN_MID_PERCENT);
        assertArrayEquals(new int[]{100, 0}, autoShadow(GpuClass.NONE));
        assertArrayEquals(new int[]{SHADOW_MID_PERCENT, SHADOW_MID_DISTANCE}, autoShadow(GpuClass.IGPU_MID));
        assertArrayEquals(new int[]{SHADOW_LOW_PERCENT, SHADOW_LOW_DISTANCE}, autoShadow(GpuClass.IGPU_LOW));
    }

    @Test
    void fastRenderingOnlyWhereItIsKnownToBeFaster() {
        assertTrue(HardwareDefaults.fastFits(GpuKind.DISCRETE));
        for (GpuKind k : new GpuKind[]{GpuKind.INTEGRATED, GpuKind.SOFTWARE, GpuKind.UNKNOWN}) assertFalse(HardwareDefaults.fastFits(k), k.name());
        assertEquals(java.util.List.of("auto", "off", "67", "58", "50", "40", "33", "25"), HardwareDefaults.FAST_MODES);
    }

    @Test
    void anAddOnFromBeforeFastRenderingIsNotOfferedTheRow(@org.junit.jupiter.api.io.TempDir java.nio.file.Path mods) throws Exception {
        assertFalse(HardwareDefaults.fastOffered(mods.resolve("missing")));
        assertFalse(HardwareDefaults.fastOffered(mods));
        java.nio.file.Files.writeString(mods.resolve("antimatter-shaders-broken.jar"), "not a jar");
        jar(mods.resolve("antimatter-shaders-fabric-26.4.1-0.4.3.jar"), "ee/vance/amshaders/AmShaders.class");
        jar(mods.resolve("another-mod.jar"), HardwareDefaults.FAST_CLASS);
        assertFalse(HardwareDefaults.fastOffered(mods));
        jar(mods.resolve("antimatter-shaders-fabric-26.4.1-0.4.4.jar"), HardwareDefaults.FAST_CLASS);
        assertTrue(HardwareDefaults.fastOffered(mods));
    }

    /** Shaders issue 3: the file for playing without a loader lay in Fabric's folder. */
    @Test
    void theAddOnsFileFitsTheWayToPlay(@org.junit.jupiter.api.io.TempDir java.nio.file.Path mods) throws Exception {
        assertNull(AddOnFile.wrong(mods, 0), "no add-on");
        var plain = mods.resolve("antimatter-shaders-26.4.1-0.5.0-standalone.jar");
        jar(plain, "ee/vance/amshaders/AmShaders.class");
        for (int loader = 0; loader < 3; loader++) assertEquals(plain.getFileName().toString(), AddOnFile.wrong(mods, loader));
        assertNull(AddOnFile.wrong(mods, -1));
        jar(mods.resolve("antimatter-shaders-fabric-26.4.1-0.5.0.jar"), "fabric.mod.json");
        assertNull(AddOnFile.wrong(mods, 0), "the right one lies beside it");
        java.nio.file.Files.delete(plain);
        assertEquals("antimatter-shaders-fabric-26.4.1-0.5.0.jar", AddOnFile.wrong(mods, 1));
        assertEquals("antimatter-shaders-fabric-26.4.1-0.5.0.jar", AddOnFile.wrong(mods, -1));
        java.nio.file.Files.writeString(mods.resolve("antimatter-shaders-broken.jar"), "not a jar");
        assertNotNull(AddOnFile.wrong(mods, 1), "another name");
    }

    private static void jar(java.nio.file.Path file, String entry) throws java.io.IOException {
        try (var out = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(file))) {
            out.putNextEntry(new java.util.zip.ZipEntry(entry));
            out.closeEntry();
        }
    }
}
