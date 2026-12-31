package ee.vance.antimatter.mixin.gui;

import com.mojang.blaze3d.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only view of a builder's vertices: the exact screen bounds of deferred item decorations. */
@Mixin(BufferBuilder.class)
public interface BufferBuilderAccessor {
    @Accessor("vertices")
    int antimatter$vertices();

    @Accessor("vertexPointer")
    long antimatter$vertexPointer();

    @Accessor("vertexSize")
    int antimatter$vertexSize();

    @Accessor("offsetsByElement")
    int[] antimatter$offsets();

    @Accessor("building")
    boolean antimatter$building();
}
