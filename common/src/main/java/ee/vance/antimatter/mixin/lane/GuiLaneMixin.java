package ee.vance.antimatter.mixin.lane;

import ee.vance.antimatter.lane.LaneHolders;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Gui.class)
public abstract class GuiLaneMixin implements LaneHolders.Read {
    @Shadow @Final @Mutable private GuiRenderState guiRenderState;

    @Override
    public void antimatter$readInto(GameRenderState s) {
        guiRenderState = s.guiRenderState;
    }
}
