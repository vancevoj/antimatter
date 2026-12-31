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
                (label, value) -> Options.genericValueLabel(label, value), new OptionInstance.IntRange(0, 10),
                Config.inventoryBlur, Config::setInventoryBlur);
    }
}
