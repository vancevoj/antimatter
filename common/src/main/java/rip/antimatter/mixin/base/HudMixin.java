package rip.antimatter.mixin.base;

import rip.antimatter.hud.FpsOverlay;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class HudMixin {
    @Inject(method = "updateCameraAndRender", at = @At("HEAD"))
    private void am$flight(CallbackInfo ci) { rip.antimatter.bench.Bench.beforeFrame(); }

    @Inject(method = "updateCameraAndRender", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/gui/GuiIngame;renderGameOverlay(FZII)V"))
    private void am$hud(CallbackInfo ci) {
        if (rip.antimatter.bench.Bench.inTrial()) rip.antimatter.bench.Bench.draw();
        else {
            rip.antimatter.hud.Autosave.draw();
            FpsOverlay.render();
            rip.antimatter.early.F3Facts.draw();
            rip.antimatter.shading.Shaders.drawNotice();
        }
        rip.antimatter.early.MemoryNotice.draw();
    }
}
