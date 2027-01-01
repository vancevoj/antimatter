package rip.antimatter.mixin.fixes;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.mesher.Given;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The same for water around such a block. */
@Mixin(LiquidBlockRenderer.class)
public abstract class NeighborLightFluidMixin {
    @WrapOperation(method = "getLightColor", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;getLightColor(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)I"))
    private int antimatter$given(BlockAndTintGetter level, BlockPos at, Operation<Integer> original) {
        BlockState state = level.getBlockState(at);
        return state.emissiveRendering(level, at) ? Given.light(level, state, at) : original.call(level, at);
    }
}
