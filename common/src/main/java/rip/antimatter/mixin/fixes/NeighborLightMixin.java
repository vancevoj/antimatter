package rip.antimatter.mixin.fixes;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import rip.antimatter.mesher.Given;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** A block that draws itself at full brightness does not make the blocks beside it as bright: they get the light it gives (Snapshot.around, for what the game builds itself). */
@Mixin(targets = "net.minecraft.client.renderer.block.ModelBlockRenderer$AmbientOcclusionFace")
public abstract class NeighborLightMixin {
    @WrapOperation(method = "calculate", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/ModelBlockRenderer$Cache;getLightColor(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)I"))
    private int antimatter$given(@Coerce Object cache, BlockState state, BlockAndTintGetter level, BlockPos at, Operation<Integer> original, @Local(argsOnly = true) BlockPos self) {
        return at != self && state.emissiveRendering(level, at) ? Given.light(level, state, at) : original.call(cache, state, level, at);
    }
}
