package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import ee.vance.antimatter.early.Glow;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetTooltipHolder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** What a control remembers for the look of Video Settings. Nothing is made for controls of other screens. */
@Mixin(AbstractWidget.class)
abstract class GlowWidgetMixin implements GlowUi.Look {
    @Unique private Glow.State antimatter$state;
    @Unique private OptionInstance<?> antimatter$option;
    @Unique private Tooltip antimatter$tip;
    @Shadow @Final private WidgetTooltipHolder tooltip;

    @Override
    public Tooltip antimatter$shown() {
        return tooltip.get();
    }

    @Override
    public Glow.State antimatter$state() {
        return antimatter$state == null ? antimatter$state = new Glow.State() : antimatter$state;
    }

    @Override
    public OptionInstance<?> antimatter$option() {
        return antimatter$option;
    }

    @Override
    public void antimatter$option(OptionInstance<?> option) {
        antimatter$option = option;
    }

    @Override
    public Tooltip antimatter$tip() {
        return antimatter$tip;
    }

    @Override
    public void antimatter$tip(Tooltip tip) {
        antimatter$tip = tip;
    }
}
