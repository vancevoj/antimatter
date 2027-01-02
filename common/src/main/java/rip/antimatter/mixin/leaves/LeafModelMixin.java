package rip.antimatter.mixin.leaves;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rip.antimatter.terrain.LeafCulling;

/** The model of the leaf block that is being built has only the sides that are to be drawn. */
@Mixin(BlockRenderDispatcher.class)
abstract class LeafModelMixin {
    @ModifyReturnValue(method = "getBlockModel", at = @At("RETURN"))
    private BlockStateModel antimatter$sides(BlockStateModel model, BlockState state) {
        return state.getBlock() instanceof LeavesBlock ? LeafCulling.model(state, model, (BlockRenderDispatcher) (Object) this) : model;
    }
}
