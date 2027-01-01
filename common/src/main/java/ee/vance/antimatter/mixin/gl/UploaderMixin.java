package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.core.Mem;
import ee.vance.antimatter.gl.GL;
import ee.vance.antimatter.gl.Layout;
import ee.vance.antimatter.terrain.Land;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.BufferUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** This client has one fixed eight-word layout with four independently enabled attributes. */
@Mixin(Tessellator.class)
abstract class UploaderMixin {
    @Shadow private boolean hasColor, hasTexture, hasBrightness, hasNormals, isDrawing;
    @Shadow private int vertexCount, drawMode, rawBufferIndex;
    @Shadow private int[] rawBuffer;
    // Forge shares a static upload buffer. Use private storage on both clients.
    @Unique private ByteBuffer am$data;
    @Shadow private void reset() { throw new AssertionError(); }
    @Unique private static final Layout[] am$formats = new Layout[16];

    @Inject(method = "draw", at = @At("HEAD"), cancellable = true)
    private void am$draw(CallbackInfoReturnable<Integer> ci) {
        if (!isDrawing || rawBufferIndex != vertexCount * 8L || rawBufferIndex < 0
                || rawBufferIndex > Integer.MAX_VALUE / 4 || rawBuffer == null || rawBufferIndex > rawBuffer.length) return;
        int bytes = rawBufferIndex * 4;
        isDrawing = false;
        if (vertexCount > 0) {
            int format = (hasColor ? 1 : 0) | (hasTexture ? 2 : 0) | (hasBrightness ? 4 : 0) | (hasNormals ? 8 : 0);
            if (Land.capture(rawBuffer, vertexCount, drawMode, format)) {
                reset();
                ci.setReturnValue(bytes);
                return;
            }
            Layout layout = am$formats[format];
            if (layout == null) am$formats[format] = layout = new Layout(8, 0, hasColor ? 5 : -1,
                    hasTexture ? 3 : -1, hasBrightness ? 7 : -1, hasNormals ? 6 : -1, true);
            if (am$data == null || am$data.capacity() < bytes) {
                // Rain and particle counts change by a few quads at a time. Keep some room
                // for the next draw, with at most 64 KiB extra per tessellator.
                int spare = Math.min(65536, Math.min(bytes >>> 1, Integer.MAX_VALUE - bytes));
                am$data = BufferUtils.createByteBuffer(Math.max(65536, bytes + spare));
            }
            am$data.clear();
            am$data.limit(bytes);
            Mem.copy(rawBuffer, 0, Mem.address(am$data), rawBufferIndex);
            GL.draw(drawMode, am$data, vertexCount, layout);
        }
        reset();
        ci.setReturnValue(bytes);
    }
}
