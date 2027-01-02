package rip.antimatter.mixin.model;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Direct model writes: one reservation per cube in vanilla's own BufferBuilder, then the builder's counters are set
 * exactly as after the same number of complete vertices written through its fast entity path.
 */
@Mixin(BufferBuilder.class)
public interface BufferBuilderModelAccess {
    @Accessor("buffer")
    ByteBufferBuilder antimatter$mBuffer();

    @Accessor("format")
    VertexFormat antimatter$mFormat();

    @Accessor("primitiveTopology")
    PrimitiveTopology antimatter$mMode();

    @Accessor("vertices")
    int antimatter$mVertices();

    @Accessor("vertices")
    void antimatter$mSetVertices(int vertices);

    @Accessor("vertexPointer")
    void antimatter$mSetVertexPointer(long pointer);

    @Accessor("elementsToFill")
    int antimatter$mElementsToFill();

    @Accessor("building")
    boolean antimatter$mBuilding();
}
