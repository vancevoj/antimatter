package rip.antimatter.mixin.mesher;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** A block that draws itself at full brightness does not make the blocks beside it as bright: they get the light it gives (Build.given, for what the game builds itself). */
@Mixin(BlockModelLighter.class)
abstract class NeighborLightMixin {
    @WrapOperation(method = "prepareQuadAmbientOcclusion", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/BlockModelLighter$Cache;getLightCoords(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)I"))
    private int antimatter$given(@Coerce Object cache, BlockState state, BlockAndTintGetter level, BlockPos at, Operation<Integer> original, @Local(argsOnly = true) BlockPos self) {
        if (at == self || !state.emissiveRendering()) return original.call(cache, state, level, at);
        int p = LightCoordsUtil.BrightnessGetter.DEFAULT.packedBrightness(level, at), own = state.getLightEmission();
        return LightCoordsUtil.block(p) < own ? LightCoordsUtil.withBlock(p, own) : p;
    }
}
