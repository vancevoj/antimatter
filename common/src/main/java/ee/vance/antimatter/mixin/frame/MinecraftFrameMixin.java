package ee.vance.antimatter.mixin.frame;

import ee.vance.antimatter.frame.FrameHooks;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Frame timeline marks. Everything else in Antimatter hangs off these three points. */
@Mixin(Minecraft.class)
public abstract class MinecraftFrameMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void antimatter$begin(boolean renderLevel, CallbackInfo ci) {
        FrameHooks.begin();
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;updateDisplay()V"))
    private void antimatter$submit(boolean renderLevel, CallbackInfo ci) {
        FrameHooks.submit();
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;updateDisplay()V", shift = At.Shift.AFTER))
    private void antimatter$present(boolean renderLevel, CallbackInfo ci) {
        FrameHooks.present();
    }
}
