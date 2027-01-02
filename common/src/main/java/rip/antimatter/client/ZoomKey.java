package rip.antimatter.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/** The key for the zoom, in Controls. */
public final class ZoomKey {
    public static final KeyMapping KEY = new KeyMapping("key.antimatter.zoom", InputConstants.Type.KEYSYM, InputConstants.KEY_C,
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("antimatter", "keys")));

    private ZoomKey() {
    }

    /** Minecraft 26 lets several actions share a key: saving a hotbar keeps C as well. */
    public static KeyMapping make() {
        return KEY;
    }

    static boolean is(InputConstants.Key key) {
        return KEY.key.equals(key) && key != InputConstants.UNKNOWN;
    }

    static String name() {
        return KEY.getTranslatedKeyMessage().getString();
    }
}
