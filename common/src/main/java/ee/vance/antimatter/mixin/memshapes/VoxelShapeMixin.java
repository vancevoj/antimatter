package ee.vance.antimatter.mixin.memshapes;

import ee.vance.antimatter.memory.ShapeSlot;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.VarHandle;

/** Lets the shape pass hand a shape the shared copy of its voxel grid. */
@Mixin(VoxelShape.class)
public abstract class VoxelShapeMixin implements ShapeSlot {
    @Shadow
    @Final
    @Mutable
    protected DiscreteVoxelShape shape;

    /** The grid is no longer final: a shape handed to another thread without a lock must still be seen with it. */
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$whole(DiscreteVoxelShape grid, CallbackInfo ci) {
        VarHandle.releaseFence();
    }

    @Override
    public DiscreteVoxelShape antimatter$voxels() {
        return shape;
    }

    @Override
    public void antimatter$voxels(DiscreteVoxelShape voxels) {
        this.shape = voxels;
    }
}
