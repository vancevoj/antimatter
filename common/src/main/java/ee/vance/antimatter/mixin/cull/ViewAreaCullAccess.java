package ee.vance.antimatter.mixin.cull;

import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ViewArea.class)
public interface ViewAreaCullAccess {
    @Invoker("getRenderSectionAt")
    SectionRenderDispatcher.RenderSection antimatter$sectionAt(BlockPos pos);
}
