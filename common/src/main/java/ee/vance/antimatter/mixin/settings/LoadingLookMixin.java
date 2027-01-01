package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.client.LoadingLook;
import ee.vance.antimatter.early.GlowLoading;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.resources.ResourceLocation;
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

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIIIFFIIII)V"))
    private void antimatter$star(GuiGraphics g, ResourceLocation logo, int x, int y, int w, int h, float u, float v, int uw, int vh, int tw, int th, Operation<Void> op) {
        if (ee.vance.antimatter.early.InstantWindow.showing())
            ee.vance.antimatter.early.InstantWindow.progress(.65f + .35f * reload.getActualProgress());
        if (!LoadingLook.on()) {
            op.call(g, logo, x, y, w, h, u, v, uw, vh, tw, th);
            return;
        }
        if (v != 0) return;   // the second half of the logo
        if (antimatter$look == null) antimatter$look = new GlowLoading();
        LoadingLook.draw(antimatter$look, g, reload.getActualProgress());
    }

    @Inject(method = "drawProgressBar", at = @At("HEAD"), cancellable = true)
    private void antimatter$bar(CallbackInfo ci) {
        if (LoadingLook.on()) ci.cancel();
    }
}
