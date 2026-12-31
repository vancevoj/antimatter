package ee.vance.antimatter.mixin.wgdensity;

import net.minecraft.util.CubicSpline;
import net.minecraft.util.ToFloatFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** Keep Minecraft's complete validation and min/max computation after every coordinate change. */
@Mixin(CubicSpline.Multipoint.class)
public interface SplineFactory {
    @Invoker("create")
    static <C, I extends ToFloatFunction<C>> CubicSpline.Multipoint<C, I> antimatter$create(
            I coordinate, float[] positions, List<CubicSpline<C, I>> values, float[] derivatives) {
        throw new AssertionError();
    }
}
