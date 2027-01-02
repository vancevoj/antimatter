package rip.antimatter.mixin.base;

import rip.antimatter.land.Land;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(RenderGlobal.class)
abstract class LandSections implements Land.Sections, rip.antimatter.early.F3Facts.Chunks {
    @Shadow private int renderersLoaded;
    @Shadow private int renderersBeingRendered;

    @Override public String am$chunks() {
        return rip.antimatter.early.F3Facts.part(renderersBeingRendered, renderersLoaded, "drawn");
    }

    @Shadow private WorldRenderer[] worldRenderers;
    @Override public WorldRenderer[] am$sections() { return worldRenderers; }
}
