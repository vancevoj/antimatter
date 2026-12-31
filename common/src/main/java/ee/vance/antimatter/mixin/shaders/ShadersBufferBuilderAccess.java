package ee.vance.antimatter.mixin.shaders;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Vertex count, last vertex and format of a builder (the shader pack paths: extended vertex, separate AO). */
@Mixin(BufferBuilder.class)
public interface ShadersBufferBuilderAccess {
    @Accessor("vertices")
    int antimatter$shadersVertices();

    @Accessor("vertexPointer")
    long antimatter$shadersVertexPointer();

    @Accessor("format")
    VertexFormat antimatter$shadersFormat();
}
