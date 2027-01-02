package rip.antimatter.mixin.base;

import rip.antimatter.terrain.LeafModel;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BlockRendererDispatcher.class)
abstract class Leaves {
    @Redirect(method = "renderBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/BlockRendererDispatcher;getModelForState(Lnet/minecraft/block/state/IBlockState;)Lnet/minecraft/client/renderer/block/model/IBakedModel;"))
    private IBakedModel am$leaves(BlockRendererDispatcher dispatcher, IBlockState state, IBlockState original,
                                  BlockPos pos, IBlockAccess view, BufferBuilder buffer) {
        return LeafModel.select(dispatcher.getModelForState(state), state, view, pos);
    }
}
