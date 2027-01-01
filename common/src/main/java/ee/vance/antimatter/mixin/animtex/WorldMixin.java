package ee.vance.antimatter.mixin.animtex;

import ee.vance.antimatter.gl.Atlas;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class WorldMixin {
    @Inject(method = "renderWorld", at = @At("HEAD"))
    private void am$begin(float partial, long deadline, CallbackInfo ci) { Atlas.beginLand(); }
}
