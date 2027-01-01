package ee.vance.antimatter.mixin.base;

import ee.vance.antimatter.core.Mem;
import ee.vance.antimatter.gl.Sink;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.vertex.VertexFormat;
import org.spongepowered.asm.mixin.*;

import java.nio.ByteBuffer;

@Mixin(BufferBuilder.class)
abstract class BufferBuilderMixin implements Sink {
    @Shadow private ByteBuffer byteBuffer;
    @Shadow private int vertexCount;
    @Shadow private double xOffset, yOffset, zOffset;
    @Shadow private VertexFormat vertexFormat;

    @Shadow protected abstract void growBuffer(int more);

    @Override public void am$put(int[] v, int ints) {
        int at = vertexCount * vertexFormat.getSize();
        if (at + ints * 4 + 64 > byteBuffer.capacity()) growBuffer(ints * 4 + 64);
        Mem.copy(v, 0, Mem.address(byteBuffer) + at, ints);
        vertexCount += ints * 4 / vertexFormat.getSize();
    }

    @Override public double am$x() { return xOffset; }
    @Override public double am$y() { return yOffset; }
    @Override public double am$z() { return zOffset; }
}
