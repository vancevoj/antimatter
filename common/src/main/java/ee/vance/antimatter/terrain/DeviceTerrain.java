package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.gpu.ComputePipeline;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuCaps;

/**
 * Keeps an unchanged command list resident between depth tests. Only the previous test's
 * successful boxes can have switched on instances. Reset precisely those switches before
 * the next test, leaving every CPU-checked address and draw count in place.
 */
final class DeviceTerrain {
    static final boolean ENABLED = ee.vance.antimatter.core.Feature.DEVICE_TERRAIN.on();
    private static final int GROUP = 64;
    private static final long MAX_BLOCK = 128L << 20; // GL 4.3 minimum shader storage block limit
    private static ComputePipeline reset;
    private static boolean disabled;
    private static boolean verified;
    static long passes;
    static long savedBytes;

    private DeviceTerrain() {}

    static boolean supported(GpuCaps caps) {
        return caps.compute && caps.storageBuffers && caps.multiDrawIndirect && caps.persistentMapping
                && (caps.apiMajor > 4 || caps.apiMajor == 4 && caps.apiMinor >= 3);
    }

    /** The box pass and the compute shader share these bounds and the same range table. */
    static boolean fits(int tests, int candidates, int layers, int stride, int maxRun,
                        long bytes, long capacity, long visibility) {
        return candidates > 0 && candidates <= tests && tests <= GROUP * 65535
                && layers > 0 && layers <= 32 && stride == 8 * layers && maxRun == 1
                && (long) stride * tests <= MAX_BLOCK && visibility >= tests * 4L && visibility <= MAX_BLOCK
                && bytes >= 20 && bytes % 20 == 0 && capacity >= bytes && capacity <= MAX_BLOCK;
    }

    static boolean ready() {
        if (disabled || ee.vance.antimatter.api.ShaderBridge.packActive()) return false;
        if (reset != null) return true;
        try {
            if (!supported(Gpu.caps())) {
                disabled = true;
                return false;
            }
            reset = Gpu.device().createCompute("terrain_reset", "Tests", "Visibility", "Ranges", "Commands");
            return true;
        } catch (Throwable failure) {
            return disable(failure);
        }
    }

    /**
     * Runs after phase 1, whose commands are never in a test range. The three writable/readable
     * slots already have their box-pass bindings. Slot 0 temporarily supplies the exact test count.
     */
    static boolean reset(int testBuffer, int tests, long bytes) {
        try {
            TerrainGl.storage(0, testBuffer);
            var encoder = Gpu.device().encoder();
            // Order the writes after the prior frame's command reads and visibility readback copy.
            encoder.computeBarrier();
            encoder.bindCompute(reset);
            encoder.dispatch((tests + GROUP - 1) / GROUP, 1, 1);
            encoder.computeBarrier(); // make zeroes visible to this frame's atomics and indirect draws
            if (!verified) {
                int error = Gpu.device().pollError();
                if (error != 0) throw new IllegalStateException("compute validation error " + error);
                verified = true;
            }
            passes++;
            savedBytes += bytes;
            return true;
        } catch (Throwable failure) {
            return disable(failure);
        }
    }

    private static boolean disable(Throwable failure) {
        disabled = true;
        Log.warn("Terrain: keeping CPU command fills after device reset failed (" + failure + ")");
        return false;
    }

    static void delete() {
        if (reset != null) {
            reset.close();
            reset = null;
        }
        verified = false;
    }
}
