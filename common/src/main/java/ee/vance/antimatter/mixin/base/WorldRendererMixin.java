package ee.vance.antimatter.mixin.base;

import ee.vance.antimatter.gl.Sink;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.VertexFormat;
import org.spongepowered.asm.mixin.*;

import java.nio.*;

@Mixin(WorldRenderer.class)
abstract class WorldRendererMixin implements Sink {
    @Shadow private ByteBuffer byteBuffer;
    @Shadow private IntBuffer rawIntBuffer;
    @Shadow private int vertexCount;
    @Shadow private double xOffset, yOffset, zOffset;
    @Shadow private VertexFormat vertexFormat;

    @Shadow protected abstract void growBuffer(int more);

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
