package ee.vance.antimatter.machine;

import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuCaps;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.early.G1Room;
import ee.vance.antimatter.early.HardwareDefaults;
import ee.vance.antimatter.early.HardwareDefaults.GpuKind;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Probe the active adapter for hardware recommendations. Live scheduling still uses measured frame costs.
 *
 * <p>GPU facts come from the GPU layer's capability probe ({@link GpuCaps}), so the same fields fill from renderpearl's
 * DeviceInfo on 26.x. The display refresh rate is a windowing fact (GLFW here, SDL on 26.x).
 */
public final class Machine {

    // CPU and memory, known at class init.
    public static final int THREADS = Runtime.getRuntime().availableProcessors();
    public static final long MAX_HEAP = Runtime.getRuntime().maxMemory();
    public static final long TOTAL_RAM = HardwareDefaults.totalRam();
    public static final String OS = System.getProperty("os.name", "?") + " " + System.getProperty("os.arch", "");
    public static final String JAVA = System.getProperty("java.vm.name", "?") + " " + System.getProperty("java.version", "?");

    // GPU, filled on the render thread at the first frame.
    private static boolean glDone;
    public static String glVendor = "?";
    public static String glRenderer = "?";
    public static String glVersion = "?";
    public static int glMajor;
    public static int glMinor;
    public static GpuKind gpuKind = GpuKind.UNKNOWN;
    public static long vramKb = -1;
    public static int refreshHz;
    public static boolean bufferStorage;
    public static boolean multiDrawIndirect;
    public static boolean computeShaders;
    public static boolean timerQuery;
    public static boolean shaderStorage;
    public static boolean directStateAccess;

    private Machine() {
    }

    /** The adapter was probed (the first frame ran {@link #initGl}). */
    public static boolean ready() {
        return glDone;
    }

    public static void initGl() {
        if (glDone) {
            return;
        }
        glDone = true;
        try {
            GpuCaps caps = Gpu.caps();
            glVendor = caps.vendor;
            glRenderer = caps.renderer;
            glVersion = caps.version;
            glMajor = caps.apiMajor;
            glMinor = caps.apiMinor;
            bufferStorage = caps.persistentMapping;
            multiDrawIndirect = caps.multiDrawIndirect;
            computeShaders = caps.compute;
            shaderStorage = caps.storageBuffers;
            directStateAccess = caps.directStateAccess;
            timerQuery = caps.timestamps;
            vramKb = caps.vramKb;
            gpuKind = HardwareDefaults.classify(glVendor, glRenderer);
            if (gpuKind == GpuKind.SOFTWARE) {
                vramKb = -1; // software rasterizers report system memory
            }
            refreshHz = refresh();
        } catch (Throwable t) {
            Log.error("Machine probe failed, using standard settings", t);
        }
        Log.info(summary());
        boolean indirect = multiDrawIndirect && (glMajor > 4 || glMajor == 4 && glMinor >= 3);
        long window = 0;
        try {
            window = net.minecraft.client.Minecraft.getInstance().getWindow().getWindow();
        } catch (Throwable ignored) {
        }
        long display = HardwareDefaults.displayPixels(window);
        HardwareDefaults defaults = HardwareDefaults.choose(gpuKind,
                indirect, THREADS, TOTAL_RAM, MAX_HEAP, glRenderer, display);
        Config.recommend(defaults);
        Log.info("Recommended " + defaults + ", effective workers=" + Feature.LIMIT_WORKERS.on()
                + ", reuse=" + Feature.LONGER_REUSE.on() + ", direct=" + Feature.DIRECT_SOLIDS.on()
                + ", " + G1Room.status());
        Log.info(String.format(Locale.ROOT, "Render scale auto: plain %s, shader packs %s (%s, %s)",
                pct(defaults.worldScale()), pct(defaults.packScale()),
                switch (HardwareDefaults.classOf(gpuKind, glVendor, glRenderer)) {
                    case IGPU_MID -> "integrated, mid class";
                    case IGPU_LOW -> "integrated, low class";
                    case NONE -> gpuKind == GpuKind.INTEGRATED ? "integrated, high class"
                            : gpuKind.name().toLowerCase(Locale.ROOT);
                },
                display > 0 ? displayMode(window) : "display unknown"));

    }

    private static int refresh() {
        long monitor = GLFW.glfwGetPrimaryMonitor();
        try {
            long window = net.minecraft.client.Minecraft.getInstance().getWindow().getWindow();
            long m = GLFW.glfwGetWindowMonitor(window);
            if (m != 0) {
                monitor = m;
            }
        } catch (Throwable ignored) {
        }
        if (monitor == 0) {
            return 0;
        }
        GLFWVidMode mode = GLFW.glfwGetVideoMode(monitor);
        return mode == null ? 0 : mode.refreshRate();
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add(String.format("CPU: %d threads, RAM %s, heap max %s, %s, %s", THREADS, gb(TOTAL_RAM), gb(MAX_HEAP), OS, JAVA));
        out.add(String.format("GPU: %s (%s), %s, GL %s", glRenderer, glVendor, gpuKind.name().toLowerCase(Locale.ROOT), glVersion));
        List<String> f = new ArrayList<>();
        if (bufferStorage) f.add("persistent buffers");
        if (multiDrawIndirect) f.add("multi-draw indirect");
        if (computeShaders) f.add("compute");
        if (shaderStorage) f.add("SSBO");
        if (directStateAccess) f.add("DSA");
        if (timerQuery) f.add("GPU timers");
        out.add("GPU paths: " + (f.isEmpty() ? "GL 3.2 baseline" : String.join(", ", f))
                + (vramKb > 0 ? String.format(", VRAM %.1f GB", vramKb / 1048576.0) : "")
                + (refreshHz > 0 ? ", display " + refreshHz + " Hz" : ""));
        return out;
    }

    public static String summary() {
        return "Machine: " + String.join(" | ", lines());
    }

    private static String pct(int percent) {
        return percent >= 100 ? "off" : percent + "%";
    }

    private static String displayMode(long window) {
        long monitor = window == 0 ? 0 : GLFW.glfwGetWindowMonitor(window);
        if (monitor == 0) monitor = GLFW.glfwGetPrimaryMonitor();
        GLFWVidMode mode = monitor == 0 ? null : GLFW.glfwGetVideoMode(monitor);
        return mode == null ? "display unknown" : mode.width() + "x" + mode.height();
    }

    private static String gb(long bytes) {
        return bytes <= 0 ? "?" : String.format("%.1f GB", bytes / 1073741824.0);
    }
}
