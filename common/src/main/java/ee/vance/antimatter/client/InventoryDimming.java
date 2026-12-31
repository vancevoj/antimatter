package ee.vance.antimatter.client;

import ee.vance.antimatter.core.Config;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/** Scale the existing gradient so the original shading is exactly at the midpoint. */
public final class InventoryDimming {
    private InventoryDimming() {}

    public static OptionInstance<Integer> option() {
        return new OptionInstance<>("antimatter.options.inventoryDimming",
                OptionInstance.cachedConstantTooltip(Component.translatable("antimatter.options.inventoryDimming.tooltip")),
                (label, value) -> Component.translatable("options.generic_value", label, switch (value) {
                    case 0 -> Component.translatable("options.off");
                    case 50 -> Component.translatable("antimatter.options.inventoryDimming.default");
                    default -> Component.literal(value + "%");
                }), new OptionInstance.IntRange(0, 100), Config.inventoryDimming, Config::setInventoryDimming);
    }

    public static int shade(int color, int level) {
        int alpha = color >>> 24;
        int scaled = level <= 50 ? (alpha * level + 25) / 50
                : alpha + ((255 - alpha) * (level - 50) + 25) / 50;
        return (color & 0x00ffffff) | (scaled << 24);
    }
}
