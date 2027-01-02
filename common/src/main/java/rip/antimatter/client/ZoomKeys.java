package rip.antimatter.client;

import net.minecraft.client.settings.KeyBinding;

/** Minecraft gives a key to one action only. {@link Zoom} looks at its key by itself, so it takes none away: it stays out of Minecraft's list of actions by key. */
final class ZoomKeys {
    private ZoomKeys() {
    }

    static void alone(KeyBinding key) {
        KeyBinding.KEYBIND_ARRAY.remove(key.getKeyDescription());
    }
}
