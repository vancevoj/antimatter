package ee.vance.antimatter.modern;

import com.mojang.renderpearl.util.PlatformUtil;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.linux.DynamicLinkLoader;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Intel graphics under Linux: a list of four draws or more that lies in a buffer (the game draws its land that way) is
 * turned into commands by a small shader of Mesa's, and the graphics card then reads its own command stream where the
 * shader wrote. On Meteor Lake with Mesa 26.1 the card does not come back from there now and then, most often in the
 * first seconds of a world: it works at full speed for seven seconds, the kernel resets it, and every program that uses
 * it dies ("6s timeout reached when waiting for VK semaphore"). The real game does the same. Mesa's OpenGL takes the same
 * way from a hundred draws on. Mesa has a setting for how long a list must be for that, read from this process when the
 * game opens the driver. No list is that long.
 */
public final class DriverLists {
    private static final String NAME = "generated_indirect_threshold", NEVER = "2147483647";
    private static String state = "not needed (no Intel graphics under Linux)";
    private static boolean done;

    private DriverLists() {
    }

    /** Before the first call of the game into Vulkan or OpenGL. */
    public static synchronized void beforeDriver() {
        if (done) return;
        done = true;
        if (PlatformUtil.IS_WINDOWS || PlatformUtil.IS_MACOS || !intel()) return;
        if (!Feature.INTEL_LISTS.on()) {
            state = "off, Mesa writes the commands with a shader";
            return;
        }
        if (System.getenv(NAME) != null) {
            state = "set from outside to " + System.getenv(NAME);
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long setenv = DynamicLinkLoader.dlsym(DynamicLinkLoader.dlopen((CharSequence) null, DynamicLinkLoader.RTLD_LAZY), "setenv");
            if (setenv == 0 || JNI.invokePPI(MemoryUtil.memAddress(stack.ASCII(NAME)), MemoryUtil.memAddress(stack.ASCII(NEVER)), 0, setenv) != 0) {
                state = "could not be set";
                Log.warn("Intel graphics: Mesa could not be told to read draw lists directly");
                return;
            }
            state = "on, the card reads draw lists directly";
            Log.info("Intel graphics: Mesa reads draw lists directly instead of writing commands with a shader, which can hang the card");
        } catch (Throwable t) {
            state = "failed: " + t;
            Log.warn("Intel graphics: Mesa could not be told to read draw lists directly: " + t);
        }
    }

    /** Whether any graphics card of this PC is Intel's: the game may still choose another one, which does not know the setting. */
    private static boolean intel() {
        try (DirectoryStream<Path> cards = Files.newDirectoryStream(Path.of("/sys/class/drm"), "renderD*")) {
            for (Path card : cards) {
                try {
                    if (Files.readString(card.resolve("device/vendor")).trim().equalsIgnoreCase("0x8086")) return true;
                } catch (IOException other) {
                    // a card without a PCI number
                }
            }
            return false;
        } catch (IOException hidden) {
            return true; // a sandbox without /sys: setting it does no harm elsewhere
        }
    }
}
