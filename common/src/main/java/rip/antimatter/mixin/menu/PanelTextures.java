package rip.antimatter.mixin.menu;

import rip.antimatter.client.Dark;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureManager.class)
abstract class PanelTextures {
    @Inject(method = "bindTexture", at = @At("HEAD"), cancellable = true)
    private void am$panel(ResourceLocation key, CallbackInfo ci) {
        if (Dark.panel(key)) ci.cancel();
    }
    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void am$reset(CallbackInfo ci) { Dark.reload(); }
}
