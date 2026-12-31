package ee.vance.antimatter.mixin.shapememo;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.ShapeMemo;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;

/**
 * {@code Shapes.joinIsNotEmpty} while block states build their caches reuses recent results for the same
 * shapes and operation by identity. It is a pure function of two immutable shapes, and block states share their shape objects (every full
 * block the same cube, every state of a block that ignores a property the same shape), so the 18 face support checks
 * per state repeat the same merges thousands of times.
 */
@Mixin(Shapes.class)
public abstract class ShapesJoinMixin {
    @WrapMethod(method = "joinIsNotEmpty(Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/BooleanOp;)Z")
    private static boolean antimatter$memo(VoxelShape a, VoxelShape b, BooleanOp op, Operation<Boolean> original) {
        return ShapeMemo.join(a, b, op, original);
    }
}
