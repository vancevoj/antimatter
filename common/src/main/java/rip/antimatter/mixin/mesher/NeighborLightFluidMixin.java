package rip.antimatter.mixin.mesher;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The same for water around such a block. */
@Mixin(FluidRenderer.class)
abstract class NeighborLightFluidMixin {
    @WrapOperation(method = "getLightCoords", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/LightCoordsUtil;getLightCoords(Lnet/minecraft/world/level/BlockAndLightGetter;Lnet/minecraft/core/BlockPos;)I"))
    private int antimatter$given(BlockAndLightGetter level, BlockPos at, Operation<Integer> original) {
        BlockState state = level.getBlockState(at);
        if (!state.emissiveRendering()) return original.call(level, at);
        int p = LightCoordsUtil.BrightnessGetter.DEFAULT.packedBrightness(level, at), own = state.getLightEmission();
        return LightCoordsUtil.block(p) < own ? LightCoordsUtil.withBlock(p, own) : p;
    }
}
