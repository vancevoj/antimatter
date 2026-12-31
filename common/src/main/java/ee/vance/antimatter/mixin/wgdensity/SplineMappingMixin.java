package ee.vance.antimatter.mixin.wgdensity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.worldgen.DensityPass;
import ee.vance.antimatter.worldgen.SplineMap;
import net.minecraft.util.CubicSpline;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions.Spline;
import net.minecraft.world.level.levelgen.DensityFunctions.Spline.Coordinate;
import net.minecraft.world.level.levelgen.DensityFunctions.Spline.Point;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only intercept the spline walk belonging to the current noise chunk visitor. */
@Mixin(Spline.class)
public abstract class SplineMappingMixin {
    @WrapOperation(method = "mapAll", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSpline;mapAll(Lnet/minecraft/util/CubicSpline$CoordinateVisitor;)Lnet/minecraft/util/CubicSpline;"))
    private CubicSpline<Point, Coordinate> antimatter$mapSpline(
            CubicSpline<Point, Coordinate> tree, CubicSpline.CoordinateVisitor<Coordinate> coordinates,
            Operation<CubicSpline<Point, Coordinate>> original, @Local(argsOnly = true) DensityFunction.Visitor visitor) {
        DensityPass pass = DensityPass.active(visitor);
        if (pass == null || !(tree instanceof CubicSpline.Multipoint<?, ?>)) return original.call(tree, coordinates);
        pass.visitingTree();
        // The visitor may have registered new caches before throwing. Never retry it.
        return SplineMap.map(tree, coordinates, SplineFactory::antimatter$create);
    }
}
