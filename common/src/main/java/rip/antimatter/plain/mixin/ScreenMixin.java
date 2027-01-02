package rip.antimatter.plain.mixin;

import rip.antimatter.plain.PlainHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Screen.class)
abstract class ScreenMixin {
    @Inject(method = {"init(II)V", "rebuildWidgets"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;init()V", shift = At.Shift.AFTER))
    private void antimatter$made(CallbackInfo ci) {
        PlainHooks.post(new ScreenEvent.Init.Post((Screen) (Object) this));
    }

    @Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("RETURN"))
    private void antimatter$drawn(GuiGraphicsExtractor g, int x, int y, float delta, CallbackInfo ci) {
        if (Minecraft.getInstance().gui.screen() == (Object) this) PlainHooks.post(new ScreenEvent.Render.Post((Screen) (Object) this, g));
    }
}
