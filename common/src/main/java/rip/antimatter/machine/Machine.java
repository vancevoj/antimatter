package rip.antimatter.machine;

import com.mojang.blaze3d.systems.RenderSystem;
import rip.antimatter.core.Config;
import rip.antimatter.core.Log;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.early.HardwareDefaults.GpuKind;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.Locale;

/** What this computer is, for the recommended settings. The graphics facts come from the game's own device. */
public final class Machine {
    public static final int THREADS = Runtime.getRuntime().availableProcessors();
    public static final long MAX_HEAP = Runtime.getRuntime().maxMemory();
    public static final long TOTAL_RAM = HardwareDefaults.totalRam();
    public static final String OS = System.getProperty("os.name", "?") + " " + System.getProperty("os.arch", "");
    public static final String JAVA = System.getProperty("java.vm.name", "?") + " " + System.getProperty("java.version", "?");

    private static boolean done;
    /** "Vulkan" or "OpenGL": what the game draws with. */
    public static String backend = "?";
    public static String glVendor = "?";
    public static String glRenderer = "?";
    public static String driver = "?";
    public static GpuKind gpuKind = GpuKind.UNKNOWN;
    public static long vramKb = -1;
    public static int refreshHz;

    private Machine() {
    }

    public static boolean ready() {
        return done;
    }

    /** Once the device exists: the first frame, or the shaders of the game when they load before it. */
    public static synchronized void probe() {
        if (done) return;
        done = true;
        long pixels = 0;
        try {
            var device = RenderSystem.getDevice();
            backend = device.getBackendName();
            glVendor = device.getVendor();
            glRenderer = device.getRenderer();
            driver = device.getVersion();
            gpuKind = HardwareDefaults.classify(glVendor, glRenderer);
            var monitor = Minecraft.getInstance().getWindow().findBestMonitor();
            if (monitor != null) {
                refreshHz = Math.round(monitor.getCurrentMode().getRefreshRate());
                pixels = (long) monitor.getCurrentMode().getWidth() * monitor.getCurrentMode().getHeight();
            }
        } catch (Throwable t) {
            Log.error("Machine probe failed, using standard settings", t);
        }
        Log.info(summary());
        HardwareDefaults d = HardwareDefaults.choose(gpuKind, true, THREADS, TOTAL_RAM, MAX_HEAP, glRenderer, pixels);
        HardwareDefaults defaults = new HardwareDefaults(d.limitWorkers(), d.longerReuse(), false, d.heapRoom(), d.worldScale(), d.packScale());
        Config.recommend(defaults);
        Log.info("Recommended " + defaults);
    }

    public static List<String> lines() {
        return List.of(String.format(Locale.ROOT, "CPU: %d threads, RAM %s, heap max %s, %s, %s", THREADS, gb(TOTAL_RAM), gb(MAX_HEAP), OS, JAVA),
                String.format(Locale.ROOT, "GPU: %s (%s), %s, %s, driver %s%s", glRenderer, glVendor, gpuKind.name().toLowerCase(Locale.ROOT), backend, driver, refreshHz > 0 ? ", display " + refreshHz + " Hz" : ""));
    }

    public static String summary() {
        return "Machine: " + String.join(" | ", lines());
    }

    private static String gb(long bytes) {
        return bytes <= 0 ? "?" : String.format(Locale.ROOT, "%.1f GB", bytes / 1073741824.0);
    }
}
