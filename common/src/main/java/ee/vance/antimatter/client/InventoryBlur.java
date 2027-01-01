package ee.vance.antimatter.client;

import ee.vance.antimatter.core.Config;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;

/** Separate from the normal menu blur. The inventory keeps rendering the live world. */
public final class InventoryBlur {
    public static final String KEY = Config.INVENTORY_BLUR_KEY;

    private InventoryBlur() {}

    public static OptionInstance<Integer> menu() {
        return new OptionInstance<>("options.accessibility.menu_background_blurriness",
                OptionInstance.cachedConstantTooltip(Component.translatable("options.accessibility.menu_background_blurriness.tooltip")),
                InventoryBlur::value, new OptionInstance.IntRange(0, 10), Config.menuBlur, Config::setMenuBlur);
    }

    private static Component value(Component label, Integer level) {
        return level == 0 ? Component.translatable("options.generic_value", label, Component.translatable("options.off"))
                : Options.genericValueLabel(label, level);
    }

    public static OptionInstance<Integer> option() {
        return new OptionInstance<>("antimatter.options.inventoryBlur",
                OptionInstance.cachedConstantTooltip(Component.translatable("antimatter.options.inventoryBlur.tooltip")),
                InventoryBlur::value, new OptionInstance.IntRange(0, 10),
                Config.inventoryBlur, Config::setInventoryBlur);
    }
}
