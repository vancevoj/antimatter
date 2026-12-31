package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.terrain.Sections;
import net.minecraft.client.renderer.RegionRenderCacheBuilder;
import net.minecraft.client.renderer.chunk.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A finished section goes to the store in one piece, instead of layer by layer into four buffers. */
@Mixin(ChunkRenderWorker.class)
abstract class WorkerMixin {
    @Shadow @Final private ChunkRenderDispatcher chunkRenderDispatcher;
    @Shadow @Final private RegionRenderCacheBuilder regionRenderCacheBuilder;

    @Inject(method = "processTask", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/ChunkCompileTaskGenerator;getCompiledChunk()Lnet/minecraft/client/renderer/chunk/CompiledChunk;"), cancellable = true)
    private void am$finish(ChunkCompileTaskGenerator g, CallbackInfo ci) {
        if (!Sections.on()) return;
        Sections.finish(chunkRenderDispatcher, g, regionRenderCacheBuilder == null);
        ci.cancel();
    }
}
