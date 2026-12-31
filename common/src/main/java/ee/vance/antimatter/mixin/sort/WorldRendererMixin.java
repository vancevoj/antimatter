package ee.vance.antimatter.mixin.sort;

import ee.vance.antimatter.core.*;
import ee.vance.antimatter.terrain.Sorter;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.VertexFormat;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

/** Far faces first, as the game sorts them, without an object for every face. */
@Mixin(WorldRenderer.class)
abstract class WorldRendererMixin {
    @Shadow private ByteBuffer byteBuffer;
    @Shadow private int vertexCount;
    @Shadow private double xOffset, yOffset, zOffset;
    @Shadow private VertexFormat vertexFormat;

    @Inject(method = "sortVertexData", at = @At("HEAD"), cancellable = true)
    private void am$sort(float x, float y, float z, CallbackInfo ci) {
        if (!Feature.SORT.on()) return;
        Sorter.sort(Mem.address(byteBuffer), vertexCount / 4, vertexFormat.getIntegerSize(), (float) (x + xOffset), (float) (y + yOffset), (float) (z + zOffset));
        ci.cancel();
    }
}
