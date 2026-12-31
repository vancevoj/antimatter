package net.minecraft.client.renderer.chunk;

import com.mojang.blaze3d.vertex.MeshData;
import it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Later versions build a section's mesh here; 1.20.1 does it inside its rebuild task, which fills these results. This
 * class of Antimatter's own holds what the fast compiler asks the game's compiler for.
 */
public class SectionCompiler {
    private static SectionCompiler instance;

    private final BlockRenderDispatcher blockRenderer;
    private final BlockEntityRenderDispatcher blockEntityRenderer;

    private SectionCompiler(BlockRenderDispatcher blocks, BlockEntityRenderDispatcher blockEntities) {
        blockRenderer = blocks;
        blockEntityRenderer = blockEntities;
    }

    public static SectionCompiler get() {
        SectionCompiler c = instance;
        if (c == null) {
            Minecraft mc = Minecraft.getInstance();
            instance = c = new SectionCompiler(mc.getBlockRenderer(), mc.getBlockEntityRenderDispatcher());
        }
        return c;
    }

    public <E extends BlockEntity> void handleBlockEntity(Results to, E entity) {
        BlockEntityRenderer<E> renderer = blockEntityRenderer.getRenderer(entity);
        if (renderer == null) return;
        if (renderer.shouldRenderOffScreen(entity)) to.globalBlockEntities.add(entity);
        else to.blockEntities.add(entity);
    }

    public static final class Results {
        public final List<BlockEntity> globalBlockEntities = new ArrayList<>();
        public final List<BlockEntity> blockEntities = new ArrayList<>();
        public final Map<RenderType, MeshData> renderedLayers = new Reference2ObjectArrayMap<>();
        public VisibilitySet visibilitySet = new VisibilitySet();
        public MeshData.SortState transparencyState;

        public void release() { renderedLayers.values().forEach(MeshData::close); }
    }
}
