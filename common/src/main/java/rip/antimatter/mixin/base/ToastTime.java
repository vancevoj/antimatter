package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(targets = "net.minecraft.client.gui.toasts.GuiToast$ToastInstance")
abstract class ToastTime {
    @ModifyConstant(method = {"getVisibility", "render"}, constant = @Constant(floatValue = 600f))
    private float am$slide(float duration) { return Feature.UI_SNAPPY.on() ? 1f : duration; }
    @ModifyConstant(method = "render", constant = @Constant(longValue = 600L))
    private long am$delay(long duration) { return Feature.UI_SNAPPY.on() ? 1L : duration; }
}
