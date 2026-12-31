package ee.vance.antimatter.mixin.leaves;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves next to leaves, only where sections are built: items, falling blocks and entities keep all their faces. */
@Mixin(ModelBlockRenderer.class)
abstract class LeafFaceMixin {
    @Unique private LeafCulling.Leaf antimatter$leaf;
    @Unique private int antimatter$shared;

    @Inject(method = "tesselateBlock", at = @At("HEAD"), cancellable = true)
    private void antimatter$look(BlockQuadOutput output, float x, float y, float z, BlockAndTintGetter level, BlockPos pos, BlockState state, BlockStateModel model, long seed, CallbackInfo ci) {
        LeafCulling.Leaf leaf = level instanceof RenderSectionRegion region ? LeafCulling.leaf(region, state) : null;
        antimatter$leaf = leaf;
        antimatter$shared = leaf == null ? 0 : LeafCulling.mask((RenderSectionRegion) level, state, pos);
        if (antimatter$shared == LeafCulling.ALL) ci.cancel(); // leaves on all sides
    }

    @ModifyReturnValue(method = "shouldRenderFace(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/core/BlockPos;)Z", at = @At("RETURN"))
    private boolean antimatter$face(boolean visible, @Local(argsOnly = true) Direction side) {
        return visible && (antimatter$shared & 1 << side.ordinal()) == 0;
    }

    @ModifyVariable(method = "putQuadWithTint", at = @At("HEAD"), argsOnly = true)
    private BakedQuad antimatter$surface(BakedQuad quad, @Local(argsOnly = true) BlockPos pos) {
        LeafCulling.Leaf leaf = antimatter$leaf;
        return leaf == null ? quad : LeafCulling.surface(leaf, antimatter$shared, pos, quad);
    }
}
