package ee.vance.antimatter.mixin.sectionpick;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.renderer.SectionOcclusionGraph$Node")
public interface NodePickAccess {
    @Accessor("section") SectionRenderDispatcher.RenderSection antimatter$section();
}
