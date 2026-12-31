package ee.vance.antimatter.mixin.gridunion;

import ee.vance.antimatter.memory.GridUnion;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.BitSet;

/** Keep all mod hooks on Shapes, coordinate merging and shape construction. */
@Mixin(BitSetDiscreteVoxelShape.class)
public abstract class GridJoinMixin implements GridUnion.Access {
    @Shadow @Final private BitSet storage;
    @Shadow private int xMin;
    @Shadow private int yMin;
    @Shadow private int zMin;
    @Shadow private int xMax;
    @Shadow private int yMax;
    @Shadow private int zMax;

    @Override
    public BitSet antimatter$unionBits() {
        return storage;
    }

    @Override
    public void antimatter$setUnionBounds(int x0, int y0, int z0, int x1, int y1, int z1) {
        xMin = x0;
        yMin = y0;
        zMin = z0;
        xMax = x1;
        yMax = y1;
        zMax = z1;
    }

    @Inject(method = "join", at = @At("HEAD"), cancellable = true)
    private static void antimatter$grid(DiscreteVoxelShape a, DiscreteVoxelShape b, @Coerce Object x, @Coerce Object y, @Coerce Object z,
                                       BooleanOp op, CallbackInfoReturnable<BitSetDiscreteVoxelShape> cir) {
        BitSetDiscreteVoxelShape result = GridUnion.join(a, b, x, y, z, op);
        if (result != null) {
            cir.setReturnValue(result);
        }
    }
}
