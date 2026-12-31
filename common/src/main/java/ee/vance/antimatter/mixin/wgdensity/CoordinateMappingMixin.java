package ee.vance.antimatter.mixin.wgdensity;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.worldgen.DensityPass;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions.Spline.Coordinate;
import org.spongepowered.asm.mixin.Mixin;

/** Stock spline coordinates contain direct holders after the world seed has been applied. */
@Mixin(Coordinate.class)
public abstract class CoordinateMappingMixin {
    @WrapMethod(method = "mapAll", require = 0)
    private Coordinate antimatter$mapCoordinate(DensityFunction.Visitor visitor, Operation<Coordinate> original) {
        DensityPass pass = DensityPass.active(visitor);
        Coordinate node = (Coordinate) (Object) this;
        if (pass == null || !(node.function() instanceof Holder.Direct<DensityFunction> direct)) {
            return original.call(visitor);
        }
        return pass.coordinate(node, direct.value());
    }
}
