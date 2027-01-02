package rip.antimatter.mixin.wgaquifer;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rip.antimatter.worldgen.AquiferFast;

@Mixin(NoiseChunk.class)
abstract class NoiseChunkAquiferMixin {
    @WrapOperation(method = "lambda$new$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/Aquifer;computeSubstance(Lnet/minecraft/world/level/levelgen/DensityFunction$FunctionContext;D)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState antimatter$fill(Aquifer aquifer, DensityFunction.FunctionContext at, double density, Operation<BlockState> game) {
        if (aquifer instanceof AquiferFast.Fast fast && AquiferFast.active()) return fast.antimatter$compute(at, density);
        return game.call(aquifer, at, density);
    }
}
