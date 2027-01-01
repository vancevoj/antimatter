package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.terrain.Land;
import ee.vance.antimatter.mesher.Builds;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    @Shadow private WorldRenderer[] worldRenderers;
    @Shadow private int glRenderListBase;

    @Inject(method = "clipRenderersByFrustum", at = @At("HEAD"))
    private void am$publish(CallbackInfo ci) { Builds.publish(); }

    @Inject(method = "loadRenderers", at = @At("RETURN"))
    private void am$size(CallbackInfo ci) {
        Land.reset(glRenderListBase, worldRenderers);
    }

    @Inject(method = "setWorldAndLoadRenderers", at = @At("HEAD"))
    private void am$clear(WorldClient world, CallbackInfo ci) { Land.reset(0, null); }
}
