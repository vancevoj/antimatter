package rip.antimatter.mixin.leaves;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import rip.antimatter.terrain.LeafCulling;

/** Which leaf block is built next. Its model is asked for somewhere else ({@link LeafModelMixin}): by the game here, or by a loader's renderer that takes the block over. */
@Mixin(SectionCompiler.class)
abstract class LeafFaceMixin {
    @ModifyExpressionValue(method = "compile*", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState antimatter$next(BlockState state, @Local(argsOnly = true) RenderSectionRegion region, @Local(ordinal = 2) BlockPos pos) {
        LeafCulling.next(region, pos, state);
        return state;
    }

    @Inject(method = "compile*", at = @At("RETURN"))
    private void antimatter$done(CallbackInfoReturnable<SectionCompiler.Results> ci) {
        LeafCulling.done();
    }
}
