package ee.vance.antimatter.mixin.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The compiled mesh's translucent centroids (identity tells which mesh a remembered order belongs to). */
@Mixin(SectionRenderDispatcher.CompiledSection.class)
public interface CompiledSectionSortAccess {
    @Accessor("transparencyState")
    MeshData.SortState antimatter$transparencyState();
}
