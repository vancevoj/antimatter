package ee.vance.antimatter.early;

import ee.vance.antimatter.early.DeviceTable.Tier;
import ee.vance.antimatter.early.HardwareDefaults.GpuClass;
import ee.vance.antimatter.early.HardwareDefaults.GpuKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real GL_VENDOR and GL_RENDERER strings (Windows drivers, Mesa on Linux, macOS, translation layers) and the kind,
 * render scale class, entry flag and device tier each must get. Strings marked "probed" were read on real machines (EGL
 * surfaceless); the rest are the forms the drivers print (Mesa's device tables, driver release notes, user logs).
 */
class GpuStringsTest {
    private static final long GIB = 1L << 30, MIB = 1L << 20;
    private static final long KB_GIB = 1L << 20;

    private record Case(String vendor, String renderer, GpuKind kind, GpuClass cls, Tier tier) {
    }

    private static Case c(String vendor, String renderer, GpuKind kind, GpuClass cls, Tier tier) {
        return new Case(vendor, renderer, kind, cls, tier);
    }

    private static final Case[] CASES = {
            // ---------------------------------------------------------------- NVIDIA
            c("NVIDIA Corporation", "NVIDIA GeForce RTX 4060/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE), // probed
            c("NVIDIA Corporation", "NVIDIA GeForce RTX 4070 SUPER/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("NVIDIA Corporation", "NVIDIA GeForce RTX 4050 Laptop GPU/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("NVIDIA Corporation", "NVIDIA GeForce RTX 3060/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("NVIDIA Corporation", "NVIDIA GeForce GTX 1650/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("NVIDIA Corporation", "NVIDIA GeForce GTX 1060 6GB/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("NVIDIA Corporation", "GeForce GTX 970/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("NVIDIA Corporation", "NVIDIA GeForce GT 1030/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("NVIDIA Corporation", "GeForce GT 730/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("NVIDIA Corporation", "NVIDIA GeForce MX450/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("NVIDIA Corporation", "NVIDIA GeForce MX 150/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("NVIDIA Corporation", "GeForce GTX 750 Ti/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("NVIDIA Corporation", "GeForce GTX 660/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("NVIDIA Corporation", "Quadro P620/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("NVIDIA Corporation", "NVIDIA T600/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("NVIDIA Corporation", "NVIDIA RTX A2000/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("NVIDIA Corporation", "Quadro RTX 4000/PCIe/SSE2", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            // Zink over NVIDIA's Vulkan driver, and NVK (probed: Zink)
            c("Mesa", "zink Vulkan 1.4(NVIDIA GeForce RTX 4060 (NVIDIA_PROPRIETARY))", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("Mesa", "zink Vulkan 1.4(NVIDIA GeForce RTX 3070 (NVK GA104))", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            // nouveau's GL driver: boot clocks on most cards, no table
            c("nouveau", "NV167", GpuKind.UNKNOWN, GpuClass.NONE, Tier.UNKNOWN),
            c("nouveau", "NVE7", GpuKind.UNKNOWN, GpuClass.NONE, Tier.UNKNOWN),

            // ---------------------------------------------------------------- AMD discrete
            c("ATI Technologies Inc.", "AMD Radeon RX 6600", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("ATI Technologies Inc.", "AMD Radeon RX 7900 XTX", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("ATI Technologies Inc.", "Radeon RX 580 Series", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("ATI Technologies Inc.", "AMD Radeon (TM) R9 380 Series", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("ATI Technologies Inc.", "Radeon RX Vega 64", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("ATI Technologies Inc.", "Radeon (TM) RX 560 Series", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("ATI Technologies Inc.", "Radeon RX 550 / 550 Series", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("ATI Technologies Inc.", "AMD Radeon R7 200 Series", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("ATI Technologies Inc.", "AMD Radeon R7 250", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("ATI Technologies Inc.", "AMD Radeon HD 7700 Series", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            // Windows drivers also print "Radeon (TM)" with a space
            c("ATI Technologies Inc.", "AMD Radeon (TM) R7 370 Series", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("ATI Technologies Inc.", "AMD Radeon (TM) RX 560 Series", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("AMD", "AMD Radeon RX 6600 (radeonsi, navi23, LLVM 15.0.6, DRM 3.49, 6.1.0-18-amd64)", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("AMD", "AMD Radeon RX 7600 (radeonsi, navi33, ACO, DRM 3.57, 6.8.0)", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("AMD", "AMD Radeon RX 6800M (radeonsi, navi22, ACO)", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("AMD", "AMD Radeon Pro W6600 (radeonsi, navi23, ACO)", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("X.Org", "AMD Radeon RX 480 Graphics (POLARIS10, DRM 3.42.0, 5.15.0, LLVM 13.0.1)", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),

            // ---------------------------------------------------------------- AMD integrated
            c("AMD", "AMD Radeon Graphics (radeonsi, raphael_mendocino, ACO, DRM 3.61)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW), // probed
            c("AMD", "AMD Radeon 610M (radeonsi, raphael_mendocino, ACO)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("ATI Technologies Inc.", "AMD Radeon(TM) Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("ATI Technologies Inc.", "AMD Radeon(TM) 680M", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("ATI Technologies Inc.", "AMD Radeon 780M Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("ATI Technologies Inc.", "AMD Radeon(TM) 890M Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("AMD", "AMD Radeon 780M (radeonsi, phoenix, LLVM 17.0.6, DRM 3.57, 6.8.0)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("AMD", "AMD Radeon Graphics (radeonsi, gfx1103_r1, ACO, DRM 3.59)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("AMD", "AMD Radeon 890M Graphics (radeonsi, gfx1150, ACO, DRM 3.59)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("AMD", "AMD Radeon Graphics (radeonsi, rembrandt, LLVM 15.0.7, DRM 3.54)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("AMD", "AMD Custom GPU 0405 (radeonsi, vangogh, LLVM 15.0.7, DRM 3.54)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("AMD", "AMD VANGOGH (DRM 3.42.0, 5.13.0-valve21, LLVM 12.0.1)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("ATI Technologies Inc.", "AMD Radeon(TM) Vega 8 Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("ATI Technologies Inc.", "AMD Radeon(TM) RX Vega 10 Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("ATI Technologies Inc.", "Radeon RX Vega 11 Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("AMD", "AMD Radeon Graphics (radeonsi, renoir, LLVM 15.0.7, DRM 3.49)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("AMD", "AMD RENOIR (DRM 3.40.0, 5.10.0-21-amd64, LLVM 11.0.1)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("X.Org", "AMD RAVEN (DRM 3.40.0, 5.10.0, LLVM 11.0.1)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("AMD", "AMD Radeon Vega 8 Graphics (raven, LLVM 15.0.7, DRM 3.49)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("AMD", "AMD Radeon Graphics (radeonsi, gfx90c, ACO)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("ATI Technologies Inc.", "AMD Radeon R7 Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("ATI Technologies Inc.", "AMD Radeon(TM) R5 Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("X.Org", "AMD STONEY (DRM 3.40.0, 5.10.0, LLVM 11.0.1)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("ATI Technologies Inc.", "AMD Radeon HD 7660D", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("ATI Technologies Inc.", "AMD Radeon (TM) R5 Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("ATI Technologies Inc.", "AMD Radeon (TM) Vega 8 Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            // Mesa without a marketing name prints the family, with a revision suffix on some
            c("AMD", "AMD GFX1103_R1 (radeonsi, gfx1103_r1, ACO, DRM 3.54)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            // Strix Halo: integrated, discrete class
            c("ATI Technologies Inc.", "AMD Radeon(TM) 8060S Graphics", GpuKind.INTEGRATED, GpuClass.NONE, Tier.IGPU_HIGH),
            c("AMD", "AMD Radeon 8060S Graphics (radeonsi, gfx1151, ACO, DRM 3.61)", GpuKind.INTEGRATED, GpuClass.NONE, Tier.IGPU_HIGH),

            // ---------------------------------------------------------------- Intel integrated
            c("Intel", "Mesa Intel(R) Graphics (MTL)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID), // probed (laptop)
            c("Intel", "Mesa Intel(R) Arc(tm) Graphics (MTL)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Intel", "Intel(R) Arc(TM) Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Intel", "Intel(R) Arc(TM) 140V GPU (16GB)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Intel", "Mesa Intel(R) Graphics (LNL)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Intel", "Intel(R) Iris(R) Xe Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Intel", "Mesa Intel(R) Xe Graphics (TGL GT2)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Intel", "Mesa Intel(R) Graphics (ADL GT2)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Intel", "Mesa Intel(R) Graphics (RPL-P)", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Intel", "Intel(R) UHD Graphics 620", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Intel(R) UHD Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Mesa Intel(R) UHD Graphics 620 (KBL GT2)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Mesa Intel(R) UHD Graphics 770 (ADL-S GT1)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Mesa Intel(R) UHD Graphics (TGL GT1)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Mesa Intel(R) UHD Graphics (JSL)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Mesa Intel(R) Graphics (ADL-N)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Intel(R) HD Graphics 4000", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Intel(R) Iris(R) Plus Graphics", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Intel(R) Iris(R) Pro Graphics 580", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel Open Source Technology Center", "Mesa DRI Intel(R) HD Graphics 520 (Skylake GT2)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel Open Source Technology Center", "Mesa DRI Intel(R) Haswell Mobile", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel Open Source Technology Center", "Mesa DRI Intel(R) Ivybridge Mobile", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Intel", "Mesa Intel(R) HD Graphics 500 (APL 2)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("Mesa", "zink Vulkan 1.3(Intel(R) Graphics (MTL) (MESA_INTEL))", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Microsoft Corporation", "D3D12 (Intel(R) UHD Graphics 620)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),

            // ---------------------------------------------------------------- Intel discrete
            c("Intel", "Intel(R) Arc(TM) A770 Graphics", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("Intel", "Mesa Intel(R) Arc(tm) A770 Graphics (DG2)", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("Intel", "Intel(R) Arc(TM) A370M Graphics", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("Intel", "Intel(R) Arc(TM) B580 Graphics", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("Intel", "Intel(R) Arc(TM) Pro A60M Graphics", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("Intel", "Mesa Intel(R) Graphics (DG2)", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("Intel", "Mesa Intel(R) Graphics (BMG G21)", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE),
            c("Intel", "Intel(R) Iris(R) Xe MAX Graphics", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),
            c("Intel", "Mesa Intel(R) Iris(R) Xe MAX Graphics (DG1)", GpuKind.DISCRETE, GpuClass.NONE, Tier.DISCRETE_LOW),

            // ---------------------------------------------------------------- Apple, ARM
            c("Apple", "Apple M2", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Apple", "Apple M1 Pro", GpuKind.INTEGRATED, GpuClass.IGPU_MID, Tier.IGPU_MID),
            c("Apple", "Apple M3 Max", GpuKind.INTEGRATED, GpuClass.NONE, Tier.IGPU_HIGH),
            c("Apple", "Apple M2 Ultra", GpuKind.INTEGRATED, GpuClass.NONE, Tier.IGPU_HIGH),
            c("Microsoft Corporation", "D3D12 (Qualcomm(R) Adreno(TM) X1-85 GPU)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
            c("ARM", "Mali-G610 (Panfrost)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),

            // ---------------------------------------------------------------- software and virtual
            c("Mesa", "llvmpipe (LLVM 19.1.7, 256 bits)", GpuKind.SOFTWARE, GpuClass.NONE, Tier.UNKNOWN), // probed
            c("Mesa/X.org", "llvmpipe (LLVM 15.0.6, 256 bits)", GpuKind.SOFTWARE, GpuClass.NONE, Tier.UNKNOWN),
            c("Mesa", "zink Vulkan 1.3(llvmpipe (LLVM 17.0.6, 256 bits) (MESA_LLVMPIPE))", GpuKind.SOFTWARE, GpuClass.NONE, Tier.UNKNOWN),
            c("Microsoft Corporation", "GDI Generic", GpuKind.SOFTWARE, GpuClass.NONE, Tier.UNKNOWN),
            c("Microsoft Corporation", "D3D12 (Microsoft Basic Render Driver)", GpuKind.SOFTWARE, GpuClass.NONE, Tier.UNKNOWN),
            c("VMware, Inc.", "SVGA3D; build: RELEASE;  LLVM;", GpuKind.SOFTWARE, GpuClass.NONE, Tier.UNKNOWN),
            c("Mesa", "virgl (Mesa Intel(R) Xe Graphics (TGL GT2))", GpuKind.UNKNOWN, GpuClass.NONE, Tier.UNKNOWN),
            c("Google", "ANGLE (Intel, Intel(R) UHD Graphics 620 Direct3D11 vs_5_0 ps_5_0, D3D11)", GpuKind.INTEGRATED, GpuClass.IGPU_LOW, Tier.IGPU_LOW),
    };

    @Test
    void everyRealStringGetsItsKindClassAndTier() {
        StringBuilder bad = new StringBuilder();
        for (Case k : CASES) {
            GpuKind kind = HardwareDefaults.classify(k.vendor, k.renderer);
            GpuClass cls = HardwareDefaults.classOf(kind, k.vendor, k.renderer);
            // a large machine with unknown video memory, so only the adapter decides the tier
            Tier tier = DeviceTable.tier(kind, cls, k.renderer, -1, 16, 32 * GIB, 4 * GIB);
            if (kind != k.kind || cls != k.cls || tier != k.tier) {
                bad.append(String.format("%n%s | %s: got %s %s %s, want %s %s %s", k.vendor, k.renderer, kind, cls, tier,
                        k.kind, k.cls, k.tier));
            }
        }
        assertEquals("", bad.toString());
    }

    @Test
    void videoMemoryDecidesTheDiscreteClassWhenKnown() {
        String r = "NVIDIA GeForce GTX 1050/PCIe/SSE2";
        assertEquals(Tier.DISCRETE_LOW, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, r, 2048 * 1024L, 8, 16 * GIB, 4 * GIB));
        assertEquals(Tier.DISCRETE, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, "NVIDIA GeForce GTX 1050 Ti/PCIe/SSE2", 4096 * 1024L, 8, 16 * GIB, 4 * GIB));
        // 8 GB card on a 12 thread, 16 GB machine with a 4 GiB heap: high class
        assertEquals(Tier.DISCRETE_HIGH, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, "AMD Radeon RX 6600", 8 * KB_GIB, 12, 15900 * MIB, 4 * GIB));
        // the same card under a 2 GiB heap stays discrete
        assertEquals(Tier.DISCRETE, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, "AMD Radeon RX 6600", 8 * KB_GIB, 12, 16 * GIB, 2 * GIB));
        // an entry name stays entry with any memory size
        assertEquals(Tier.DISCRETE_LOW, DeviceTable.tier(GpuKind.DISCRETE, GpuClass.NONE, "NVIDIA GeForce GT 1030/PCIe/SSE2", 4 * KB_GIB, 16, 32 * GIB, 8 * GIB));
    }

    @Test
    void freeMemoryReadingsRoundUpToTheCardSize() {
        // probed: RTX 4060 with a running desktop, GL_ATI_meminfo 6645312 KB free of 8 GiB
        assertEquals(8 * KB_GIB, HardwareDefaults.cardSizeKb(6645312));
        assertEquals(8 * KB_GIB, HardwareDefaults.cardSizeKb(8 * KB_GIB));
        assertEquals(4 * KB_GIB, HardwareDefaults.cardSizeKb(3300 * 1024L));
        assertEquals(6 * KB_GIB, HardwareDefaults.cardSizeKb(4500 * 1024L));
        assertEquals(2 * KB_GIB, HardwareDefaults.cardSizeKb(1700 * 1024L));
        assertEquals(16 * KB_GIB, HardwareDefaults.cardSizeKb(14500 * 1024L));
        // probed: a Ryzen APU's 512 MiB carve-out, 503956 KB free
        assertEquals(1 * KB_GIB, HardwareDefaults.cardSizeKb(1000 * 1024L));
        assertEquals(503956, HardwareDefaults.cardSizeKb(503956));
        assertEquals(-1, HardwareDefaults.cardSizeKb(0));
        assertEquals(-1, HardwareDefaults.cardSizeKb(-5));
        // a heavily used 8 GB card (5 GiB free) never reads as more than 6 GiB, so it is not high class by mistake
        assertTrue(HardwareDefaults.cardSizeKb(5 * KB_GIB) < DeviceTable.HIGH_VRAM_KB);
    }

    @Test
    void qualityClassGivesEntryCardsTheMidIntegratedRow() {
        assertEquals(GpuClass.IGPU_MID, HardwareDefaults.qualityClass(GpuKind.DISCRETE, "NVIDIA Corporation", "NVIDIA GeForce MX450/PCIe/SSE2", 2 * KB_GIB));
        assertEquals(GpuClass.NONE, HardwareDefaults.qualityClass(GpuKind.DISCRETE, "NVIDIA Corporation", "NVIDIA GeForce RTX 4060/PCIe/SSE2", 8 * KB_GIB));
        assertEquals(GpuClass.IGPU_LOW, HardwareDefaults.qualityClass(GpuKind.INTEGRATED, "Intel", "Intel(R) UHD Graphics 620", -1));
        assertEquals(GpuClass.NONE, HardwareDefaults.qualityClass(GpuKind.INTEGRATED, "AMD", "AMD Radeon 8060S Graphics (radeonsi, gfx1151)", 512 * 1024L));
        // Distant Terrain Auto and shadow quality follow it
        assertTrue(HardwareDefaults.farSimplified("auto", HardwareDefaults.qualityClass(GpuKind.DISCRETE, null, "NVIDIA GeForce GT 1030/PCIe/SSE2", -1)));
        assertFalse(HardwareDefaults.farSimplified("auto", HardwareDefaults.qualityClass(GpuKind.INTEGRATED, null, "AMD Radeon(TM) 8060S Graphics", -1)));
        // render scale never scales discrete graphics automatically, entry class included
        assertArrayEquals(new int[]{100, 100}, HardwareDefaults.autoScale(
                HardwareDefaults.classOf(GpuKind.DISCRETE, null, "NVIDIA GeForce GT 1030/PCIe/SSE2"), 1920L * 1080));
    }

    @Test
    void machineLimitsShortenTheRows() {
        // 8 GB laptop with an RTX 3050 (4 GB): render distance 10, simulation 8
        DeviceTable lowRam = DeviceTable.of(GpuKind.DISCRETE, "NVIDIA Corporation", "NVIDIA GeForce RTX 3050 Laptop GPU/PCIe/SSE2",
                4 * KB_GIB, 12, 7800 * MIB, 2 * GIB);
        assertEquals(Tier.DISCRETE, lowRam.tier());
        assertEquals(10, lowRam.renderDistance());
        assertEquals(8, lowRam.simulationDistance());
        // 6 threads (6 cores, SMT off): simulation at most 8, render distance as the row
        DeviceTable six = DeviceTable.of(GpuKind.DISCRETE, "NVIDIA Corporation", "NVIDIA GeForce RTX 3060/PCIe/SSE2",
                12 * KB_GIB, 6, 16 * GIB, 4 * GIB);
        assertEquals(DeviceTable.DISCRETE_TABLE.renderDistance(), six.renderDistance());
        assertEquals(8, six.simulationDistance());
        // 2 cores, 4 threads, integrated: render distance 8, simulation 6
        DeviceTable four = DeviceTable.of(GpuKind.INTEGRATED, "Intel", "Intel(R) UHD Graphics 620", -1, 4, 8 * GIB, 2 * GIB);
        assertEquals(Tier.IGPU_LOW, four.tier());
        assertEquals(8, four.renderDistance());
        assertEquals(6, four.simulationDistance());
        // high class card with a tiny heap: simulation never above render distance
        DeviceTable tiny = DeviceTable.of(GpuKind.DISCRETE, GpuClass.NONE, 8 * KB_GIB, 24, 64 * GIB, 1536 * MIB);
        assertTrue(tiny.simulationDistance() <= tiny.renderDistance());
        // 32 threads, 64 GB, 8 GiB heap, 24 GB card: the high row untouched
        assertSame(DeviceTable.DISCRETE_HIGH_TABLE, DeviceTable.of(GpuKind.DISCRETE, "NVIDIA Corporation",
                "NVIDIA GeForce RTX 4090/PCIe/SSE2", 24 * KB_GIB, 32, 64 * GIB, 8 * GIB));
        // unknown machine facts never shorten anything
        assertSame(DeviceTable.IGPU_MID_TABLE, DeviceTable.of(GpuKind.INTEGRATED, "Intel", "Mesa Intel(R) Graphics (MTL)", -1, 0, -1, -1));
    }
}
