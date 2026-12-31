package ee.vance.antimatter.machine;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.DeviceInfo;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.HardwareDefaults;
import ee.vance.antimatter.early.HardwareDefaults.GpuKind;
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
            DeviceInfo info = RenderSystem.getDevice().getDeviceInfo();
            backend = info.backendName();
            glVendor = info.vendorName();
            glRenderer = info.name();
            driver = info.driverInfo();
            gpuKind = switch (info.type()) {
                case DISCRETE -> GpuKind.DISCRETE;
                case INTEGRATED -> GpuKind.INTEGRATED;
                case CPU -> GpuKind.SOFTWARE;
                default -> HardwareDefaults.classify(glVendor, glRenderer);
            };
            var monitor = Minecraft.getInstance().getWindow().findBestMonitor();
            if (monitor != null) {
                refreshHz = Math.round(monitor.currentMode().getRefreshRate());
                pixels = (long) monitor.currentMode().getWidth() * monitor.currentMode().getHeight();
            }
        } catch (Throwable t) {
            Log.error("Machine probe failed, using standard settings", t);
        }
        Log.info(summary());
        HardwareDefaults d = HardwareDefaults.choose(gpuKind, true, THREADS, TOTAL_RAM, MAX_HEAP, glRenderer, pixels);
        // Intel's Vulkan driver under Linux (Mesa) turns long lists of draws into commands with a program on the graphics card: slow,
        // and now and then the card never comes back (the real game too). There the CPU writes the list (modern/Direct). Intel's
        // driver for Windows is another one, nothing is known about it: the game's way stays there.
        boolean intel = backend.equals("Vulkan") && (glVendor + ' ' + glRenderer).toLowerCase(Locale.ROOT).contains("intel")
                && driver.toLowerCase(Locale.ROOT).contains("mesa");
        HardwareDefaults defaults = new HardwareDefaults(d.limitWorkers(), d.longerReuse(), intel, d.heapRoom(), d.worldScale(), d.packScale());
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
