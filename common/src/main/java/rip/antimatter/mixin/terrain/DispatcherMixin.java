package rip.antimatter.mixin.terrain;

import rip.antimatter.terrain.Sections;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(ChunkRenderDispatcher.class)
abstract class DispatcherMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;start()V", remap = false), require = 0)
    private void am$background(Thread worker) {
        rip.antimatter.frame.Workers.background(worker);
        worker.start();
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/lang/Runtime;availableProcessors()I", remap = false), require = 0)
    private int am$limit(Runtime runtime) {
        return rip.antimatter.frame.Workers.processors(runtime.availableProcessors());
    }

    /** The game uploads until its time for this is over, however much that is. */
    @Redirect(method = "runChunkUploads", at = @At(value = "INVOKE", target = "Ljava/lang/System;nanoTime()J", remap = false))
    private long am$time() { return Sections.on() && Sections.enough() ? Long.MAX_VALUE : System.nanoTime(); }
}
