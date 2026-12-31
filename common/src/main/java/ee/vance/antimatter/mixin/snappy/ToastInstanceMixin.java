package ee.vance.antimatter.mixin.snappy;

import ee.vance.antimatter.core.Feature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Toasts (advancements, recipes, tutorials) slide in and out over 0.6 s. Show and hide them at once. */
@Mixin(targets = "net.minecraft.client.gui.components.toasts.ToastComponent$ToastInstance")
public abstract class ToastInstanceMixin {
    @ModifyConstant(method = "getVisibility", constant = @Constant(floatValue = 600.0F), require = 0)
    private float antimatter$instantSlide(float ms) {
        return Feature.UI_SNAPPY.on() ? 1.0F : ms;
    }

    @ModifyConstant(method = "render", constant = @Constant(longValue = 600L), require = 0)
    private long antimatter$instantSlideTime(long ms) {
        return Feature.UI_SNAPPY.on() ? 1L : ms;
    }
}
