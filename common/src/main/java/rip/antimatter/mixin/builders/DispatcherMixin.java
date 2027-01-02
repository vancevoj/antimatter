package rip.antimatter.mixin.builders;

import rip.antimatter.core.*;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(ChunkRenderDispatcher.class)
abstract class DispatcherMixin {
    /** Keep a builder available for uploads on small machines. */
    @ModifyConstant(method = "<init>()V", constant = @Constant(intValue = 2))
    private int am$threads(int original) {
        if (!Feature.BUILDERS.on()) return original;
        int cores = rip.antimatter.frame.Workers.processors(Runtime.getRuntime().availableProcessors()), asked = Config.number("builders");
        // The dispatcher has five builders. Keep one available for uploads.
        return Math.min(4, asked > 0 ? asked : Math.max(1, cores - 1));
    }

    @Redirect(method = "<init>()V", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;start()V", remap = false))
    private void am$behind(Thread t) {
        rip.antimatter.frame.Workers.background(t);
        t.start();
    }
}
