package ee.vance.antimatter.mixin.particle;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Direct particle writes: one reservation per quad in vanilla's own BufferBuilder, counters as after 4 complete vertices. */
@Mixin(BufferBuilder.class)
public interface BufferBuilderParticleAccess {
    @Accessor("buffer")
    ByteBufferBuilder antimatter$pBuffer();

    @Accessor("format")
    VertexFormat antimatter$pFormat();

    @Accessor("mode")
    VertexFormat.Mode antimatter$pMode();

    @Accessor("vertices")
    int antimatter$pVertices();

    @Accessor("vertices")
    void antimatter$pSetVertices(int vertices);

    @Accessor("vertexPointer")
    void antimatter$pSetVertexPointer(long pointer);

    @Accessor("elementsToFill")
    int antimatter$pElementsToFill();

    @Accessor("building")
    boolean antimatter$pBuilding();
}
