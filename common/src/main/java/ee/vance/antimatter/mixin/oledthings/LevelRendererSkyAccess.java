package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The section grid and the occlusion graph the frame's terrain list comes from. */
@Mixin(LevelRenderer.class)
public interface LevelRendererSkyAccess {
    @Accessor("viewArea")
    ViewArea antimatter$oledViewArea();

    @Accessor("visibleSections")
    it.unimi.dsi.fastutil.objects.ObjectArrayList<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> antimatter$oledVisible();

    @Accessor("sectionOcclusionGraph")
    SectionOcclusionGraph antimatter$oledGraph();
}
