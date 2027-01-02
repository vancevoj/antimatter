package rip.antimatter.mixin.base;

import rip.antimatter.gl.Sink;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.VertexFormat;
import org.spongepowered.asm.mixin.*;

import java.nio.*;
import rip.antimatter.core.Mem;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
abstract class WorldRendererMixin implements Sink {
    @Shadow private ByteBuffer byteBuffer;
    @Shadow private IntBuffer rawIntBuffer;
    @Shadow private int vertexCount;
    @Shadow private double xOffset, yOffset, zOffset;
    @Shadow private VertexFormat vertexFormat;

    @Shadow protected abstract void growBuffer(int more);

    @Inject(method = "addVertexData", at = @At("HEAD"), cancellable = true)
    private void am$quad(int[] data, CallbackInfo ci) {
        if (data.length == 28 && vertexFormat.getIntegerSize() == 7 && rip.antimatter.core.Feature.QUAD_FAST.on()
                && byteBuffer.isDirect() && ByteOrder.nativeOrder() == byteBuffer.order()
                && vertexCount >= 0 && vertexCount * 28L + 112 <= byteBuffer.limit() && vertexCount * 7L + 28 <= rawIntBuffer.limit()) {
            Mem.copy(data, 0, Mem.address(byteBuffer) + vertexCount * 28L, 28);
            vertexCount += 4;
            rawIntBuffer.position(vertexCount * 7);
            ci.cancel();
        }
    }

    @Override public void am$put(int[] v, int ints) {
        int stride = vertexFormat.getIntegerSize();
        int at = vertexCount * stride;
        // 1.8.9 grows by integers from the current position, even for absolute writes.
        rawIntBuffer.position(at);
        if (rawIntBuffer.remaining() < ints + stride) growBuffer(ints + stride);
        rawIntBuffer.put(v, 0, ints);
        vertexCount += ints / stride;
    }

    @Override public double am$x() { return xOffset; }
    @Override public double am$y() { return yOffset; }
    @Override public double am$z() { return zOffset; }
}
