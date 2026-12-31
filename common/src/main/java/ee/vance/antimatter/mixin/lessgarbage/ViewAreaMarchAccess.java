package ee.vance.antimatter.mixin.lessgarbage;

import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ViewArea.class)
public interface ViewAreaMarchAccess {
    @Invoker("getRenderSectionAt")
    SectionRenderDispatcher.RenderSection antimatter$marchSectionAt(BlockPos pos);
}
