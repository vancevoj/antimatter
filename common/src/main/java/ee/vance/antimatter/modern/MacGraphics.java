package ee.vance.antimatter.modern;

import com.mojang.renderpearl.api.device.GpuBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanBackend;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.PreferredGraphicsApi;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Macs: which kind of graphics the game opens first. It takes Vulkan by default, which on a Mac is a layer on top of Metal. Where the graphics
 * chip is too old for it, that layer or Apple's driver ends the whole program while the game asks for its device. No error reaches the game, so it never
 * gets to OpenGL, its own second choice, and the next start ends the same way. Two things help:
 * a Mac from before 2013 (a processor without AVX2, so graphics no newer than Intel HD 4000) begins with OpenGL unless the player chose Vulkan, and
 * a start that ended while Vulkan was opened is remembered, and the next ones begin with OpenGL, until the game, Antimatter or macOS has another version.
 */
public final class MacGraphics {
    private static final String OPENING = "opening", FAILED = "failed";
    /** Tests take the same way on Linux. */
    public static final boolean MAC = System.getProperty("os.name", "").startsWith("Mac");
    private static Path note;
    private static String version = "";

    private MacGraphics() {
    }

    /** What the game would try, in the order for this Mac. forced: chosen with a launch argument, which always wins. */
    public static GpuBackend[] order(GpuBackend[] own, PreferredGraphicsApi chosen, boolean forced, Path config, String versions) {
        if (!MAC) return own;
        note = config.resolve("antimatter-mac-graphics.txt");
        version = versions + " " + System.getProperty("os.version", "?");
        String why = why(read(note), version, chosen == PreferredGraphicsApi.DEFAULT, forced, MacGraphics::old);
        if (why != null) {
            Log.info("Graphics: OpenGL first, " + why);
            own = openGlFirst(own);
        }
        if (own.length > 0 && own[0] instanceof VulkanBackend) write(OPENING);
        return own;
    }

    /** Why this start goes without Vulkan, or null. Remembers a start that ended while Vulkan was opened. */
    static String why(String before, String version, boolean usual, boolean forced, java.util.function.BooleanSupplier old) {
        if (forced) return null;
        if (before.equals(OPENING + " " + version) || before.equals(FAILED + " " + version)) {
            if (before.startsWith(OPENING)) write(FAILED);
            return "because the game ended while Vulkan was opened in an earlier start";
        }
        return usual && old.getAsBoolean() ? "this Mac's graphics are too old for Vulkan" : null;
    }

    static GpuBackend[] openGlFirst(GpuBackend[] own) {
        GpuBackend[] out = new GpuBackend[own.length];
        int n = 0;
        for (GpuBackend b : own) if (!(b instanceof VulkanBackend)) out[n++] = b;
        for (GpuBackend b : own) if (b instanceof VulkanBackend) out[n++] = b;
        return out;
    }

    /** The first picture is out: whatever was opened works here. */
    public static void works() {
        if (note == null) return;
        try {
            if (read(note).startsWith(OPENING)) Files.deleteIfExists(note);
        } catch (IOException e) {
            Log.warn("Graphics: the note about this start stays, so the next one begins with OpenGL: " + e);
        }
        note = null;
    }

    /** Apple's own tool says what the processor has. An Apple chip that runs Java for Intel has no AVX2 either, but good graphics. */
    private static boolean old() {
        if (!System.getProperty("os.arch", "").toLowerCase(Locale.ROOT).matches("x86_64|amd64")) return false;
        try {
            Process p = new ProcessBuilder("/usr/sbin/sysctl", "-i", "hw.optional.avx2_0", "sysctl.proc_translated").redirectErrorStream(true).start();
            p.getOutputStream().close();
            if (!p.waitFor(2, TimeUnit.SECONDS)) {
                p.destroy();
                return false;
            }
            return old(new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    static boolean old(String said) {
        boolean without = false;
        for (String l : said.split("\n")) {
            String s = l.replace(" ", "").trim();
            if (s.equals("sysctl.proc_translated:1")) return false;
            without |= s.equals("hw.optional.avx2_0:0");
        }
        return without;
    }

    private static String read(Path p) {
        try {
            return Files.readString(p).trim();
        } catch (IOException | RuntimeException none) {
            return "";
        }
    }

    private static void write(String what) {
        if (note == null) return;
        try {
            Files.createDirectories(note.getParent());
            Files.writeString(note, what + " " + version + "\n");
        } catch (IOException e) {
            Log.warn("Graphics: this start could not be noted: " + e);
        }
    }
}
