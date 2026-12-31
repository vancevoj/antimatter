package ee.vance.antimatter.mixin.wgdensity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.worldgen.DensityPass;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseRouter;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashMap;
import java.util.Map;

/** Only the constructor's first router walk has a private, known visitor. */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkMappingMixin {
    @Shadow @Final private Map<DensityFunction, DensityFunction> wrapped;

    @WrapOperation(method = "<init>", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/NoiseRouter;"))
    private NoiseRouter antimatter$mapRouter(NoiseRouter router, DensityFunction.Visitor visitor,
                                             Operation<NoiseRouter> original) {
        if (!NoiseChunk.class.equals(getClass()) || wrapped == null || wrapped.getClass() != HashMap.class) {
            return original.call(router, visitor);
        }
        DensityPass pass = DensityPass.begin(visitor);
        if (pass == null) return original.call(router, visitor);
        try {
            return original.call(router, visitor);
        } finally {
            pass.end();
        }
    }
}
