package rip.antimatter.mixin.wgaquifer;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.worldgen.AquiferFast;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** In 26.3 the generator itself visits every block in column order. A null answer means solid. */
@Mixin(NoiseBasedChunkGenerator.class)
abstract class AquiferFillMixin {
    @WrapOperation(method = "doFill", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/Aquifer;computeSubstance(IIID)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState antimatter$fill(Aquifer aquifer, int x, int y, int z, double density, Operation<BlockState> game) {
        if (aquifer instanceof AquiferFast.Fast fast && AquiferFast.active()) {
            return fast.antimatter$compute(x, y, z, density);
        }
        return game.call(aquifer, x, y, z, density);
    }
}
