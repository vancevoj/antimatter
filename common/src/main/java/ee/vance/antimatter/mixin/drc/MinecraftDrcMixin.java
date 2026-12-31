package ee.vance.antimatter.mixin.drc;

import ee.vance.antimatter.drc.Drc;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class MinecraftDrcMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void antimatter$drcBegin(boolean renderLevel, CallbackInfo ci) {
        Drc.frameBegin();
    }

    /** The overlay phase ends before the frame's blit (an inject, so it runs whatever wraps the blit). */
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(II)V"))
    private void antimatter$drcBeforeBlit(boolean renderLevel, CallbackInfo ci) {
        Drc.beforeBlit();
    }

    /** The window goes back to the render thread before it is destroyed (frame generation's present thread). */
    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$fgClose(CallbackInfo ci) {
        ee.vance.antimatter.fg.FrameGen.shutdown();
    }

    @Inject(method = "shouldEntityAppearGlowing", at = @At("RETURN"))
    private void antimatter$drcGlow(net.minecraft.world.entity.Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            Drc.onGlow();
        }
    }
}
