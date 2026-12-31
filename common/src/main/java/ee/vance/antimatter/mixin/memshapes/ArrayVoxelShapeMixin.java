package ee.vance.antimatter.mixin.memshapes;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.LoadWindow;
import ee.vance.antimatter.memory.ShapeIntern;
import ee.vance.antimatter.memory.ShapeSlot;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.VarHandle;

/**
 * Shapes made while loading (block constructors, mods' per-state shape tables) share equal coordinate lists and
 * voxel grids: the pack had 252k coordinate lists with 1,207 distinct contents and 76k voxel grids with about 2,400.
 * The VoxelShape objects themselves keep their identity; only their immutable insides are shared, which vanilla
 * already does (every non-aligned box shares Shapes.block()'s grid, shape constants are shared by many states).
 */
@Mixin(ArrayVoxelShape.class)
public abstract class ArrayVoxelShapeMixin {
    @Shadow
    @Final
    @Mutable
    private DoubleList xs;
    @Shadow
    @Final
    @Mutable
    private DoubleList ys;
    @Shadow
    @Final
    @Mutable
    private DoubleList zs;

    @Inject(method = "<init>(Lnet/minecraft/world/phys/shapes/DiscreteVoxelShape;Lit/unimi/dsi/fastutil/doubles/DoubleList;Lit/unimi/dsi/fastutil/doubles/DoubleList;Lit/unimi/dsi/fastutil/doubles/DoubleList;)V",
            at = @At("RETURN"))
    private void antimatter$share(DiscreteVoxelShape shape, DoubleList x, DoubleList y, DoubleList z, CallbackInfo ci) {
        if (LoadWindow.loading() && Feature.MEM_SHAPES.on()) {
            try {
                this.xs = ShapeIntern.list(this.xs);
                this.ys = ShapeIntern.list(this.ys);
                this.zs = ShapeIntern.list(this.zs);
                ShapeSlot slot = (ShapeSlot) this;
                slot.antimatter$voxels(ShapeIntern.voxels(slot.antimatter$voxels()));
            } catch (Throwable t) {
                Guard.fail(Feature.MEM_SHAPES, t);
            }
        }
        VarHandle.releaseFence(); // the lists are no longer final: as at the end of a constructor with final fields
    }
}
