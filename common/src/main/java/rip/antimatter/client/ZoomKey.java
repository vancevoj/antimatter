package rip.antimatter.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;
import rip.antimatter.mixin.zoom.KeyMappingZoomAccess;

/** The key for the zoom, in Controls. */
public final class ZoomKey {
    public static final KeyMapping KEY = new KeyMapping("key.antimatter.zoom", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C, "key.categories.antimatter");

    private ZoomKey() {
    }

    /**
     * Minecraft gives a key to one action only, and C also saves a hotbar in creative mode. {@link Zoom} hears about every key by itself,
     * so this one stays out of Minecraft's list of actions by key. It is still in Controls and in options.txt.
     */
    public static KeyMapping make() {
        KeyMappingZoomAccess.antimatter$all().remove(KEY.getName());
        return KEY;
    }

    static boolean is(InputConstants.Key key) {
        return KEY.saveString().equals(key.getName()) && key != InputConstants.UNKNOWN;
    }

    static String name() {
        return KEY.getTranslatedKeyMessage().getString();
    }
}
