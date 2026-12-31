package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtSectionCompiler {
    default net.minecraft.client.renderer.chunk.SectionCompiler.Results compile(net.minecraft.core.SectionPos pos, net.minecraft.client.renderer.chunk.RenderChunkRegion region, com.mojang.blaze3d.vertex.VertexSorting sorting, net.minecraft.client.renderer.SectionBufferBuilderPack pack, java.util.List<?> extra) { return ((net.minecraft.client.renderer.chunk.SectionCompiler) this).compile(pos, region, sorting, pack); }
}
