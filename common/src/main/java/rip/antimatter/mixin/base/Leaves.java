package rip.antimatter.mixin.base;

import rip.antimatter.terrain.LeafModel;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.util.BlockPos;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BlockRendererDispatcher.class)
abstract class Leaves {
    @Redirect(method = "renderBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/BlockRendererDispatcher;getModelFromBlockState(Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/util/BlockPos;)Lnet/minecraft/client/resources/model/IBakedModel;"))
    private IBakedModel am$leaves(BlockRendererDispatcher dispatcher, IBlockState state, IBlockAccess view, BlockPos pos) {
        return LeafModel.select(dispatcher.getModelFromBlockState(state, view, pos), state, view, pos);
    }
}
