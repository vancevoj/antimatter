package ee.vance.antimatter.mixin.mesher;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A whole quad reserved and written at once: the builder's vertex count and last-vertex pointer kept as its own writes keep them. */
@Mixin(BufferBuilder.class)
public interface MesherBufferBuilderAccess {
    @Accessor("buffer")
    ByteBufferBuilder antimatter$buffer();

    @Accessor("vertices")
    int antimatter$vertices();

    @Accessor("vertices")
    void antimatter$vertices(int v);

    @Accessor("vertexPointer")
    void antimatter$vertexPointer(long p);

    @Accessor("elementsToFill")
    int antimatter$elementsToFill();

    @Accessor("building")
    boolean antimatter$building();
}
