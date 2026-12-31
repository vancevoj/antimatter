package ee.vance.antimatter.mixin.wglean;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.worldgen.WorldgenLean;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/** Keep one bound method per noise chunk during density mapping, including recursive spline visits. */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkLeanMixin {
    @Shadow @Final private Map<DensityFunction, DensityFunction> wrapped;

    @Shadow
    private DensityFunction wrapNew(DensityFunction input) {
        throw new AssertionError();
    }

    @Unique private Function<DensityFunction, DensityFunction> antimatter$mapper;

    @WrapMethod(method = "wrap", require = 0)
    private DensityFunction antimatter$wrapDensity(DensityFunction input, Operation<DensityFunction> original) {
        if (wrapped == null || wrapped.getClass() != HashMap.class || !WorldgenLean.reuseMapper()) {
            return original.call(input);
        }
        // wrap is called while the chunk constructor is still running. Bind on the first request.
        var mapper = antimatter$mapper;
        if (mapper == null) {
            try {
                mapper = antimatter$mapper = this::wrapNew;
            } catch (Throwable t) {
                Guard.fail(Feature.WORLDGEN_LEAN, t);
                return original.call(input);
            }
        }
        // Never retry a mapping exception. The original mapping may already have registered a cache.
        return wrapped.computeIfAbsent(input, mapper);
    }
}
