package ee.vance.antimatter.mixin.lessgarbage;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.frame.GraphMarch;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** frame.lessGarbage: the occlusion graph's line of sight test toward the camera, on plain numbers (see {@link GraphMarch}). */
@Mixin(SectionOcclusionGraph.class)
public abstract class OcclusionGraphMarchMixin {
    @Shadow
    private ViewArea viewArea;

    @Inject(method = "runUpdates", at = @At("HEAD"))
    private void antimatter$marchBegin(@Coerce Object storage, Vec3 camera, java.util.Queue<?> queue, boolean smartCull,
                                       java.util.function.Consumer<?> sections, CallbackInfo ci) {
        GraphMarch.begin(storage);
    }

    @Inject(method = "runUpdates", at = @At("RETURN"))
    private void antimatter$marchEnd(CallbackInfo ci) {
        GraphMarch.end();
    }

    @WrapOperation(method = "runUpdates", at = @At(value = "NEW", target = "(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 antimatter$marchStart(double x, double y, double z, Operation<Vec3> original, @Local(argsOnly = true) Vec3 camera) {
        return GraphMarch.start(this.viewArea, camera, x, y, z, original);
    }
}
