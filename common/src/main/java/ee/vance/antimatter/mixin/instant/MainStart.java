package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.main.Main;

@Mixin(Main.class)
abstract class MainStart {
    @Inject(method = "main", at = @At("HEAD"), remap = false)
    private static void antimatter$early(String[] args, CallbackInfo ci) {
        InstantWindow.begin(args);
    }

    @Inject(method = "main", remap = false, require = 0, at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/server/Bootstrap;bootStrap()V", remap = true),
            @At(value = "INVOKE", target = "Lnet/minecraft/server/Bootstrap;validate()V", remap = true),
            @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;initRenderThread()V", remap = false)
    })
    private static void antimatter$poll(String[] args, CallbackInfo ci) {
        InstantWindow.pump();
    }
}
