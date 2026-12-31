package ee.vance.antimatter.mixin.shaders;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

/** Vanilla's compile opens the layer a shader pack moves a block to (block.properties layer.*) the way it opens any. */
@Mixin(SectionCompiler.class)
public interface ShadersSectionCompilerInvoker {
    @Invoker("getOrBeginLayer")
    BufferBuilder antimatter$getOrBeginLayer(Map<RenderType, BufferBuilder> map, SectionBufferBuilderPack pack, RenderType type);
}
