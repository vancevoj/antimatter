package ee.vance.antimatter.modern;

import com.mojang.blaze3d.platform.Window;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkPhysicalDeviceDriverProperties;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties2;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Properties;
import java.util.Set;

/**
 * AMD graphics under Linux (Mesa's RADV): the graphics card can stop for good while it copies the finished picture to
 * the screen, in the real game too, seen on Raphael with several games on the card at once. It then waits for a read of
 * the main picture, which lies compressed in memory (delta color compression). A picture made with "its format may
 * change" and no list of formats is not compressed before GFX11 (Radeon RX 7000, 700M); from there on the flag changes
 * nothing. Compression saves memory traffic (without it about five percent fewer frames on that card), so it stays on
 * until the card has stopped once: then the setting turns itself on, the next start goes without compression, and
 * nothing else steps aside. With another card or driver it goes back; the player can turn it off at any time.
 */
public final class PlainTargets {
    private static final String FILE = "antimatter-gpu.properties", KEY = "gpu.plainTargets ";
    /** Mesa's names of the cards that keep a picture compressed while a shader reads it, and heed the flag (GFX10 to 10.3). */
    private static final Set<String> CARDS = Set.of("NAVI10", "NAVI12", "NAVI14", "GFX1013", "NAVI21", "NAVI22", "NAVI23", "NAVI24", "VANGOGH", "REMBRANDT", "RAPHAEL_MENDOCINO");
    /** Card and driver version when this way round can help here, "" when not, null: not asked yet. */
    private static volatile String card;

    private PlainTargets() {
    }

    /** The flags a texture is made with. Render thread. */
    public static int flags(VulkanDevice device, int usage, GpuFormat format, int width, int height, int flags) {
        if ((usage & GpuTexture.USAGE_RENDER_ATTACHMENT) == 0 || !format.hasColorAspect() || !window(width, height)) return flags;
        if (card == null) ask(device);
        if (card.isEmpty() || !Feature.PLAIN_TARGETS.on()) return flags;
        return flags | VK12.VK_IMAGE_CREATE_MUTABLE_FORMAT_BIT;
    }

    private static boolean window(int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        Window w = mc == null ? null : mc.getWindow();
        return w == null || w.getWidth() == width && w.getHeight() == height;
    }

    private static void ask(VulkanDevice device) {
        String found = "";
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var driver = VkPhysicalDeviceDriverProperties.calloc(stack).sType$Default();
            var all = VkPhysicalDeviceProperties2.calloc(stack).sType$Default().pNext(driver);
            VK12.vkGetPhysicalDeviceProperties2(device.vkDevice().getPhysicalDevice(), all);
            String name = all.properties().deviceNameString();
            if (driver.driverID() == VK12.VK_DRIVER_ID_MESA_RADV && heeds(name)) found = name + " / " + driver.driverInfoString();
            if (!found.isEmpty()) since(found);
        } catch (Throwable t) {
            Log.warn("AMD graphics: could not tell whether the main picture should be kept uncompressed: " + t);
        }
        card = found;
    }

    /** The setting was turned on by a stop: it stays for the card and driver that stopped, not for the next ones. */
    private static void since(String found) throws IOException {
        Properties p = read();
        String when = p.getProperty(KEY + found);
        if (when != null && Feature.PLAIN_TARGETS.on()) {
            Log.info("AMD graphics: the card stopped on " + when + " with this driver, so the main picture is kept uncompressed (Settings: Uncompressed picture)");
        } else if (p.keySet().removeIf(k -> k.toString().startsWith(KEY))) {
            write(p); // turned off by the player, or another card or driver
            if (Feature.PLAIN_TARGETS.on()) {
                Config.setFeature(Feature.PLAIN_TARGETS, false);
                Log.info("AMD graphics: another card or driver than the one that stopped, so the main picture is compressed again");
            }
        }
    }

    /** Whether Mesa's name for the card ("AMD Radeon Graphics (RADV RAPHAEL_MENDOCINO)") is one of those. */
    static boolean heeds(String name) {
        int at = name.indexOf("(RADV ");
        if (at < 0) return false;
        String chip = name.substring(at + 6);
        int end = 0;
        while (end < chip.length() && (Character.isLetterOrDigit(chip.charAt(end)) || chip.charAt(end) == '_')) end++;
        return CARDS.contains(chip.substring(0, end));
    }

    /**
     * The card has stopped and the game is about to end. True: the setting is on now, so from the next start on the main
     * picture is kept uncompressed. That is the first thing to try here, nothing else has to step aside.
     */
    public static boolean remember() {
        if (card == null || card.isEmpty() || Feature.PLAIN_TARGETS.on() || !Config.stallStepAside) return false;
        try {
            Properties p = read();
            p.setProperty(KEY + card, LocalDate.now().toString());
            write(p);
        } catch (IOException e) {
            Log.warn("AMD graphics: the card stopped, and that could not be written down: " + e);
            return false;
        }
        Config.setFeature(Feature.PLAIN_TARGETS, true);
        Log.warn("AMD graphics: the card stopped answering. From the next start on the main picture is kept uncompressed with this driver (Settings: Uncompressed picture, can be turned off there); nothing else steps aside");
        return true;
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    private static void write(Properties p) throws IOException {
        Files.createDirectories(file().getParent());
        try (Writer w = Files.newBufferedWriter(file())) {
            p.store(w, "Antimatter: what this graphics card and driver stopped with. Remove a line or this file to try it again at once.");
        }
    }

    private static Properties read() throws IOException {
        Properties p = new Properties();
        if (Files.isRegularFile(file())) try (Reader r = Files.newBufferedReader(file())) {
            p.load(r);
        }
        return p;
    }
}
