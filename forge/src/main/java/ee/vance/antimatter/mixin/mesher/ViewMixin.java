package ee.vance.antimatter.mixin.mesher;

import ee.vance.antimatter.mesher.Region;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderChunk.class)
abstract class ViewMixin {
    @Redirect(method = "createRegionRenderCache", at = @At(value = "NEW", target = "net/minecraft/world/ChunkCache"))
    private ChunkCache am$view(World w, BlockPos from, BlockPos to, int edge) {
        return new Region.View(w, from, to, edge);
    }
}
