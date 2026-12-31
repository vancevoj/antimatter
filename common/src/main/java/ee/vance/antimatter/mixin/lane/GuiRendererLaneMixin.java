package ee.vance.antimatter.mixin.lane;

import ee.vance.antimatter.lane.LaneHolders;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(GuiRenderer.class)
public abstract class GuiRendererLaneMixin implements LaneHolders.Draw {
    @Shadow @Final @Mutable private GuiRenderState renderState;

    @Override
    public void antimatter$drawFrom(GameRenderState s) {
        renderState = s.guiRenderState;
    }
}
