package ee.vance.antimatter.fabric;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import it.unimi.dsi.fastutil.objects.ReferenceArraySet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;

import java.util.Set;

/**
 * Minecraft 1.20.1's way of building a chunk section, without what Fabric API's renderer changes in it: only to compare
 * Antimatter's chunks with, never used to draw.
 */
public final class PureCompile implements Operation<SectionCompiler.Results> {
    private static volatile PureCompile last;
    private final SectionCompiler of;

    private PureCompile(SectionCompiler of) {
        this.of = of;
    }

    public static Operation<SectionCompiler.Results> of(SectionCompiler c, Operation<SectionCompiler.Results> running) {
        PureCompile p = last;
        if (p == null || p.of != c) last = p = new PureCompile(c);
        return p;
    }

    @Override
    public SectionCompiler.Results call(Object... a) {
        BlockPos from = ((SectionPos) a[0]).origin();
        RenderChunkRegion region = (RenderChunkRegion) a[1];
        SectionBufferBuilderPack pack = (SectionBufferBuilderPack) a[3];
        var results = new SectionCompiler.Results();
        VisGraph graph = new VisGraph();
        if (region != null) {
            PoseStack pose = new PoseStack();
            ModelBlockRenderer.enableCaching();
            Set<RenderType> begun = new ReferenceArraySet<>(RenderType.chunkBufferLayers().size());
            RandomSource random = RandomSource.create();
            var blocks = Minecraft.getInstance().getBlockRenderer();
            for (BlockPos p : BlockPos.betweenClosed(from, from.offset(15, 15, 15))) {
                var state = region.getBlockState(p);
                if (state.isSolidRender(region, p)) graph.setOpaque(p);
                if (state.hasBlockEntity()) {
                    var entity = region.getBlockEntity(p);
                    if (entity != null) of.handleBlockEntity(results, entity);
                }
                var fluid = state.getFluidState();
                if (!fluid.isEmpty()) blocks.renderLiquid(p, region, builder(pack, begun, ItemBlockRenderTypes.getRenderLayer(fluid)), state, fluid);
                if (state.getRenderShape() == RenderShape.INVISIBLE) continue;
                BufferBuilder out = builder(pack, begun, ItemBlockRenderTypes.getChunkRenderType(state));
                pose.pushPose();
                pose.translate((float) (p.getX() & 15), (float) (p.getY() & 15), (float) (p.getZ() & 15));
                blocks.renderBatched(state, p, region, pose, out, true, random);
                pose.popPose();
            }
            if (begun.contains(RenderType.translucent())) {
                BufferBuilder glass = pack.builder(RenderType.translucent());
                if (!glass.isCurrentBatchEmpty()) {
                    glass.setQuadSorting((VertexSorting) a[2]);
                    results.transparencyState = glass.getSortState();
                }
            }
            for (RenderType t : begun) {
                MeshData mesh = pack.builder(t).endOrDiscardIfEmpty();
                if (mesh != null) results.renderedLayers.put(t, mesh);
            }
            ModelBlockRenderer.clearCache();
        }
        results.visibilitySet = graph.resolve();
        return results;
    }

    private static BufferBuilder builder(SectionBufferBuilderPack pack, Set<RenderType> begun, RenderType t) {
        BufferBuilder b = pack.builder(t);
        if (begun.add(t)) b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        return b;
    }
}
