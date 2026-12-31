package ee.vance.antimatter.gpu;

import ee.vance.antimatter.gpu.gl.GlDevice;

/**
 * Entry point of Antimatter's GPU layer. Every Antimatter feature that talks to the GPU goes through
 * {@link GpuDevice} instead of raw LWJGL calls, so the same feature code can run on renderpearl (Vulkan or OpenGL) on
 * Minecraft 26.x by swapping the backend. On 1.21.1 the only backend is OpenGL, living inside vanilla's context.
 *
 * <p>Render thread only. The device is created on first use (the first frame, through {@code Machine.initGl}).
 */
public final class Gpu {
    private static GpuDevice device;

    private Gpu() {
    }

    /** The device, created on first call. Render thread, with the game's GL context current. */
    public static GpuDevice device() {
        GpuDevice d = device;
        if (d == null) {
            d = device = GlDevice.create();
        }
        return d;
    }

    public static GpuCaps caps() {
        return device().caps();
    }
}
