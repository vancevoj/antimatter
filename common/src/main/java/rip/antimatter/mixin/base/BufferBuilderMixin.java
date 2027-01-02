package rip.antimatter.mixin.base;

import rip.antimatter.core.Mem;
import rip.antimatter.gl.Sink;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.vertex.VertexFormat;
import org.spongepowered.asm.mixin.*;

import java.nio.ByteBuffer;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BufferBuilder.class)
abstract class BufferBuilderMixin implements Sink {
    @Shadow private ByteBuffer byteBuffer;
    @Shadow private int vertexCount;
    @Shadow private java.nio.IntBuffer rawIntBuffer;

    @Inject(method="addVertexData",at=@At("HEAD"),cancellable=true)
    private void am$quad(int[] data, CallbackInfo ci) {
        if (data.length==28 && vertexFormat.getSize()==28 && rip.antimatter.core.Feature.QUAD_FAST.on()
                && byteBuffer.isDirect() && java.nio.ByteOrder.nativeOrder()==byteBuffer.order()
                && vertexCount>=0 && vertexCount*28L+112<=byteBuffer.limit() && vertexCount*7L+28<=rawIntBuffer.limit()) {
            Mem.copy(data,0,Mem.address(byteBuffer)+vertexCount*28L,28);
            vertexCount+=4;
            ((java.nio.Buffer)rawIntBuffer).position(vertexCount*7);
            ci.cancel();
        }
    }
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
