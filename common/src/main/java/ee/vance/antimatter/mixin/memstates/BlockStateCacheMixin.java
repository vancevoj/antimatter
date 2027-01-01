package ee.vance.antimatter.mixin.memstates;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.StateShare;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Each state cache's occlusion face slices are made once per shape and side, and its face sturdiness and occlusion
 * shape arrays are shared by content (StateShare).
 */
@Mixin(targets = "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase$Cache")
public abstract class BlockStateCacheMixin {
    @Shadow
    @Final
    @Mutable
    VoxelShape[] occlusionShapes;
    @Shadow
    @Final
    @Mutable
    private boolean[] faceSturdy;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/shapes/Shapes;getFaceShape(Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/core/Direction;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape antimatter$face(VoxelShape shape, Direction side, Operation<VoxelShape> op) {
        if (!Feature.MEM_STATES.on()) {
            return op.call(shape, side);
        }
        try {
            return (VoxelShape) StateShare.face(shape, side.ordinal(), () -> op.call(shape, side));
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_STATES, t);
            return op.call(shape, side);
        }
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$share(CallbackInfo ci) {
        if (!Feature.MEM_STATES.on()) {
            return;
        }
        try {
            this.faceSturdy = StateShare.bool(this.faceSturdy);
            this.occlusionShapes = (VoxelShape[]) StateShare.ref(this.occlusionShapes);
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_STATES, t);
        }
    }
}
