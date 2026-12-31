package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ViewArea.class)
public interface ViewAreaSkyAccess {
    @Invoker("getRenderSectionAt")
    SectionRenderDispatcher.RenderSection antimatter$oledSectionAt(BlockPos pos);
}
