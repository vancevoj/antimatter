package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.terrain.Land;
import java.nio.IntBuffer;
import net.minecraft.client.renderer.RenderList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderList.class)
abstract class ListsMixin {
    @Shadow private IntBuffer glLists;
    @Shadow private boolean valid, bufferFlipped;
    @Shadow public int renderChunkX, renderChunkY, renderChunkZ;
    @Shadow private double cameraX, cameraY, cameraZ;

    @Inject(method = "callLists", at = @At("HEAD"), cancellable = true)
    private void am$submit(CallbackInfo ci) {
        if (!valid || !Land.enabled()) return;
        if (!bufferFlipped) {
            glLists.flip();
            bufferFlipped = true;
        }
        if (glLists.hasRemaining()) Land.draw(glLists, renderChunkX, renderChunkY, renderChunkZ, cameraX, cameraY, cameraZ);
        ci.cancel();
    }
}
