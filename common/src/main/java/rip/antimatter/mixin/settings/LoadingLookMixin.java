package rip.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.client.LoadingLook;
import rip.antimatter.early.GlowLoading;
import net.minecraft.client.gui.GuiGraphics;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ReloadInstance;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.IntSupplier;

/** Antimatter's picture in the loading screen: black instead of red, the star instead of the two halves of the logo, and a bar of its own. */
@Mixin(LoadingOverlay.class)
abstract class LoadingLookMixin {
    @Shadow @Final private ReloadInstance reload;
    @Unique private GlowLoading antimatter$look;

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Ljava/util/function/IntSupplier;getAsInt()I"))
    private int antimatter$black(IntSupplier color, Operation<Integer> op) {
        return LoadingLook.on() ? LoadingLook.BLACK : op.call(color);
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V"))
    private void antimatter$star(GuiGraphics g, RenderPipeline pipeline, Identifier logo, int x, int y, float u, float v, int w, int h, int uw, int vh, int tw, int th, int color, Operation<Void> op) {
        if (!LoadingLook.on()) {
            op.call(g, pipeline, logo, x, y, u, v, w, h, uw, vh, tw, th, color);
            return;
        }
        if (v != 0) return;   // the second half of the logo
        if (antimatter$look == null) antimatter$look = new GlowLoading();
        LoadingLook.draw(antimatter$look, g, reload.getActualProgress(), (color >>> 24) / 255f);
    }

    @Inject(method = "drawProgressBar", at = @At("HEAD"), cancellable = true)
    private void antimatter$bar(CallbackInfo ci) {
        if (LoadingLook.on()) ci.cancel();
    }
}
