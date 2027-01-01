package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.terrain.Sections;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(ChunkRenderDispatcher.class)
abstract class DispatcherMixin {
    /** The game uploads until its time for this is over, however much that is. */
    @Redirect(method = "runChunkUploads", at = @At(value = "INVOKE", target = "Ljava/lang/System;nanoTime()J", remap = false))
    private long am$time() { return Sections.on() && Sections.enough() ? Long.MAX_VALUE : System.nanoTime(); }
}
