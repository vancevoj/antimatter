package ee.vance.antimatter.mixin.cull;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The sections vanilla draws terrain for this frame (occlusion graph result inside the frustum) and the section grid. */
@Mixin(LevelRenderer.class)
public interface LevelRendererCullAccess {
    @Accessor("visibleSections")
    ObjectArrayList<SectionRenderDispatcher.RenderSection> antimatter$visibleSections();

    @Accessor("viewArea")
    ViewArea antimatter$viewArea();
}
