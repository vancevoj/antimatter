package ee.vance.antimatter.client;

import ee.vance.antimatter.core.Config;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;

/** Separate from the normal menu blur. The inventory keeps rendering the live world. */
public final class InventoryBlur {
    public static final String KEY = Config.INVENTORY_BLUR_KEY;

    private InventoryBlur() {}

    public static OptionInstance<Integer> option() {
        return new OptionInstance<>("antimatter.options.inventoryBlur",
                OptionInstance.cachedConstantTooltip(Component.translatable("antimatter.options.inventoryBlur.tooltip")),
                Options::genericValueOrOffLabel, new OptionInstance.IntRange(0, 10),
                Config.inventoryBlur, Config::setInventoryBlur);
    }

    /** Implemented by the game renderer so the chain is always the current one after a resource reload. */
    public interface Renderer {
        void antimatter$blurInventory(int radius, float partialTick);
    }

    /** Render thread only. A modded screen can request the normal menu effect before its container background. */
    public static final class Frame {
        private long last = Long.MIN_VALUE;
        private boolean failed;

        public boolean claim(long frame) {
            // The optional frame timeline stays at zero when disabled.
            if (failed || frame != 0 && frame == last) return false;
            last = frame;
            return true;
        }

        public void disable() {
            failed = true;
        }
    }
}
