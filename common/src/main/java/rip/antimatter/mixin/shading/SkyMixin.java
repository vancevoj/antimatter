package rip.antimatter.mixin.shading;

import rip.antimatter.shading.Shaders;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class SkyMixin {
    @Inject(method = "renderSky(FI)V", at = @At("HEAD"), cancellable = true)
    private void am$sky(float partial, int pass, CallbackInfo ci) {
        if (Shaders.sky()) ci.cancel();
        else Shaders.stage("gbuffers_skybasic", 1);
    }

    @Inject(method = "renderSky(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/TextureManager;bindTexture(Lnet/minecraft/util/ResourceLocation;)V"), require = 0)
    private void am$celestial(CallbackInfo ci) { Shaders.stage("gbuffers_skytextured", 4); }

    @Inject(method = "renderSky(FI)V", at = @At("RETURN"))
    private void am$skyDone(CallbackInfo ci) { Shaders.stage(null, 0); }

    @Inject(method = "renderEntities", at = @At("HEAD"))
    private void am$entities(CallbackInfo ci) { Shaders.stage("gbuffers_entities", 11); }

    @Inject(method = "renderEntities", at = @At("RETURN"))
    private void am$entitiesDone(CallbackInfo ci) { Shaders.stage(null, 0); }

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void am$clouds(float partial, int pass, double x, double y, double z, CallbackInfo ci) {
        if (Shaders.active() && Shaders.enabled().clouds()) ci.cancel();
        else Shaders.stage("gbuffers_clouds", 20);
    }

    @Inject(method = "renderClouds", at = @At("RETURN"))
    private void am$cloudsDone(CallbackInfo ci) { Shaders.stage(null, 0); }
}
