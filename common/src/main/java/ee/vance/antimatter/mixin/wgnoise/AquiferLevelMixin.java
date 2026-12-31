package ee.vance.antimatter.mixin.wgnoise;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.worldgen.noise.Levels;
import it.unimi.dsi.fastutil.longs.Long2IntFunction;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** worldgen.density: the height of the land around underground water is remembered for the whole world (see {@link Levels}). */
@Mixin(Aquifer.NoiseBasedAquifer.class)
abstract class AquiferLevelMixin {
    @Shadow @Final private DensitySampler.Bound surfaceLevel;

    @WrapOperation(method = "surfaceLevel", at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/Long2IntMap;computeIfAbsent(JLit/unimi/dsi/fastutil/longs/Long2IntFunction;)I"))
    private int antimatter$level(Long2IntMap known, long key, Long2IntFunction level, Operation<Integer> game, @Local(ordinal = 2) int x, @Local(ordinal = 3) int z) {
        Levels levels = (Levels) ((Aquifer.NoiseBasedAquifer) (Object) this).antimatter$levels;
        return levels == null ? game.call(known, key, level) : game.call(known, key, (Long2IntFunction) k -> levels.at(this.surfaceLevel.context(), x, z, k, level));
    }
}
