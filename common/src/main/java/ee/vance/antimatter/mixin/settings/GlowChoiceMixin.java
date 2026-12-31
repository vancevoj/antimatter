package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** How many values a button has and which one is chosen. */
@Mixin(CycleButton.class)
abstract class GlowChoiceMixin<T> implements GlowUi.Choice {
    @Shadow @Final private Component name;
    @Shadow private int index;
    @Shadow @Final private CycleButton.ValueListSupplier<T> values;

    @Override
    public int antimatter$index() {
        return index;
    }

    @Override
    public int antimatter$count() {
        return values.getSelectedList().size();
    }

    @Override
    public Component antimatter$name() {
        return name;
    }
}
