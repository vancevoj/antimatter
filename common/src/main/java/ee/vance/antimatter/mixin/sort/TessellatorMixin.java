package ee.vance.antimatter.mixin.sort;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.terrain.QuadOrder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.shader.TesselatorVertexState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Tessellator.class)
abstract class TessellatorMixin {
    @Shadow private boolean hasColor, hasTexture, hasBrightness, hasNormals;
    @Shadow private int vertexCount, drawMode, rawBufferIndex;
    @Shadow private int[] rawBuffer;
    @Shadow private double xOffset, yOffset, zOffset;
    @Unique private QuadOrder am$order;

    @Inject(method = "getVertexState", at = @At("HEAD"), cancellable = true)
    private void am$sort(float x, float y, float z, CallbackInfoReturnable<TesselatorVertexState> ci) {
        if (!Feature.SORT.on() || drawMode != 7 || rawBufferIndex != vertexCount * 8
                || (vertexCount & 3) != 0 || vertexCount == 0) return;
        if (am$order == null) am$order = new QuadOrder();
        int[] data = am$order.sorted(rawBuffer, rawBufferIndex, x + (float)xOffset, y + (float)yOffset, z + (float)zOffset);
        System.arraycopy(data, 0, rawBuffer, 0, rawBufferIndex);
        ci.setReturnValue(new TesselatorVertexState(data, rawBufferIndex, vertexCount,
                hasTexture, hasBrightness, hasNormals, hasColor));
    }
}
