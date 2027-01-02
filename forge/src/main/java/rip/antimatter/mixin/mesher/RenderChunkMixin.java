package rip.antimatter.mixin.mesher;

import rip.antimatter.mesher.Detail;
import rip.antimatter.mesher.Mesher;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.chunk.ChunkCompileTaskGenerator;
import net.minecraft.client.renderer.chunk.CompiledChunk;
import net.minecraft.util.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.client.renderer.chunk.VisGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderChunk.class)
abstract class RenderChunkMixin {
    // Forge owns the cache, render layers, block models and tile entity hooks.
    @Redirect(method = "rebuildChunk", at = @At(value = "NEW", target = "net/minecraft/client/renderer/chunk/VisGraph"))
    private VisGraph am$visibility() { return Mesher.begin(); }

    @Redirect(method = "rebuildChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/ChunkCompileTaskGenerator;setCompiledChunk(Lnet/minecraft/client/renderer/chunk/CompiledChunk;)V"))
    private void am$detail(ChunkCompileTaskGenerator task, CompiledChunk mesh, float x, float y, float z, ChunkCompileTaskGenerator original) {
        Detail.build(mesh, ((RenderChunk) (Object) this).getPosition(), x, z);
        task.setCompiledChunk(mesh);
    }

    @Redirect(method = "rebuildChunk", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/BlockRendererDispatcher;renderBlock(Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/util/BlockPos;Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/client/renderer/WorldRenderer;)Z"))
    private boolean am$farBlock(BlockRendererDispatcher dispatcher, IBlockState state, BlockPos pos, IBlockAccess view,
                                WorldRenderer buffer, float x, float y, float z, ChunkCompileTaskGenerator task) {
        if (Detail.plant(state.getBlock()) && Detail.simplified(task.getCompiledChunk())) return false;
        return dispatcher.renderBlock(state, pos, view, buffer);
    }
}
