package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.terrain.TerrainSection;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Only the sections of the view around the player go into the shared terrain buffers. Other mods make sections of their own (the ships of Sable and Create Aeronautics) and draw them
 * from the buffers Minecraft gives a section, so those keep what is uploaded to them.
 */
@Mixin(ViewArea.class)
abstract class ViewSectionsMixin {
    @WrapMethod(method = "createSections")
    private void antimatter$own(SectionRenderDispatcher dispatcher, Operation<Void> original) {
        TerrainSection.View.making++;
        try {
            original.call(dispatcher);
        } finally {
            TerrainSection.View.making--;
        }
    }
}
