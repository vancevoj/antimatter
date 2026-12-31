package ee.vance.antimatter.mixin.lessgarbage;

import ee.vance.antimatter.frame.CameraFog;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * frame.lessGarbage: the mob effect fog function (blindness, darkness) is found by a plain loop over vanilla's list in
 * its order, asking each the same {@code isEnabled} question until one says yes, instead of a stream with a filter
 * lambda built on every call (three times a frame). The function type is package private: the answer goes through the
 * callback, typed loosely.
 */
@Mixin(FogRenderer.class)
public abstract class FogRendererFogMixin {
    @Shadow
    @Final
    private static List<?> MOB_EFFECT_FOG;

    @Inject(method = "getPriorityFogFunction", at = @At("HEAD"), cancellable = true)
    private static void antimatter$fogFunction(Entity entity, float partialTick, CallbackInfoReturnable<Object> cir) {
        if (CameraFog.priorityFog(MOB_EFFECT_FOG, entity, partialTick, cir)) {
            cir.cancel();
        }
    }
}
