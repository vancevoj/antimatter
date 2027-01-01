package ee.vance.antimatter.mixin.instant;

import com.mojang.blaze3d.platform.DisplayData;
import ee.vance.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Minecraft;
import ee.vance.antimatter.boot.InstantDisplay;

@Mixin(Minecraft.class)
abstract class ClientStart {
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/VirtualScreen;newWindow(Lcom/mojang/blaze3d/platform/DisplayData;Ljava/lang/String;Ljava/lang/String;)Lcom/mojang/blaze3d/platform/Window;"), index = 0)
    private DisplayData antimatter$keepMode(DisplayData d) {
        if (d.isFullscreen || !InstantWindow.fullscreen()) return d;
        return new DisplayData(d.width, d.height, d.fullscreenWidth, d.fullscreenHeight, true);
    }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void antimatter$handOver(boolean tick, CallbackInfo ci) {
        InstantDisplay.frame((Minecraft)(Object)this);
    }
}
