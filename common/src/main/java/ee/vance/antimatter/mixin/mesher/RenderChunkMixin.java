package ee.vance.antimatter.mixin.mesher;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.mesher.Mesher;
import net.minecraft.client.renderer.chunk.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderChunk.class)
abstract class RenderChunkMixin {
    @Inject(method = "rebuildChunk", at = @At("HEAD"), cancellable = true)
    private void am$build(float x, float y, float z, ChunkCompileTaskGenerator g, CallbackInfo ci) {
        if (!Feature.MESHER.on()) return;
        Mesher.build((RenderChunk) (Object) this, x, y, z, g);
        ci.cancel();
    }
}
