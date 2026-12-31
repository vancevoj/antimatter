package ee.vance.antimatter.mixin.mesher;

import ee.vance.antimatter.mesher.Mesher;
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
}
