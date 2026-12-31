package ee.vance.antimatter.mixin.oled;

import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.terrain.Oled;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

/** A sleeping copy of a compile result: same visibility through faces and block entities, no layers, no sort state. */
@Mixin(SectionRenderDispatcher.CompiledSection.class)
abstract class CompiledSectionOledMixin implements Oled.CompiledSectionAccessHolder {
    @Shadow
    @Final
    List<BlockEntity> renderableBlockEntities;
    @Shadow
    VisibilitySet visibilitySet;
    @Shadow
    MeshData.SortState transparencyState;

    @Override
    public SectionRenderDispatcher.CompiledSection antimatter$sleeping() {
        SectionRenderDispatcher.CompiledSection c = new SectionRenderDispatcher.CompiledSection();
        CompiledSectionOledMixin m = (CompiledSectionOledMixin) (Object) c;
        m.visibilitySet = visibilitySet;
        m.renderableBlockEntities.addAll(renderableBlockEntities);
        return c;
    }

    @Override
    public long antimatter$sortBytes() {
        MeshData.SortState st = transparencyState;
        // a Vector3f per translucent quad (header and three floats) plus the array slot
        return st == null ? 0 : 16 + st.centroids().length * 32L;
    }
}
