package ee.vance.antimatter.mixin.builders;

import ee.vance.antimatter.core.*;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(ChunkRenderDispatcher.class)
abstract class DispatcherMixin {
    /** The game takes as many threads as there are cores, so land being built takes time from the frames. */
    @Redirect(method = "<init>(I)V", at = @At(value = "INVOKE", target = "Ljava/lang/Runtime;availableProcessors()I", remap = false))
    private int am$threads(Runtime r) {
        int cores = r.availableProcessors(), asked = Config.number("builders");
        return !Feature.BUILDERS.on() ? cores : asked > 0 ? asked : cores <= 2 ? cores : cores <= 4 ? cores - 1 : Math.min(cores - 2, 12);
    }

    /** Ten sets of buffers per thread, 10 MB each, are far more than ever wait for their upload. */
    @ModifyConstant(method = "<init>(I)V", constant = @Constant(intValue = 10))
    private int am$buffers(int ten) { return Feature.BUILDERS.on() ? 4 : ten; }

    @Redirect(method = "<init>(I)V", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;start()V", remap = false))
    private void am$behind(Thread t) {
        if (Feature.BUILDERS.on()) t.setPriority(Thread.NORM_PRIORITY - 2);
        t.start();
    }
}
