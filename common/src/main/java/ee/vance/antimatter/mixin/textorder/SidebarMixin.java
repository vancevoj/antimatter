package ee.vance.antimatter.mixin.textorder;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.modern.Sidebar;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.world.scores.Objective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** The scoreboard at the edge is put together when something on it changed (see {@link Sidebar}). */
@Mixin(Hud.class)
abstract class SidebarMixin {
    @Shadow
    public abstract Font getFont();

    @WrapMethod(method = "displayScoreboardSidebar")
    private void antimatter$sidebar(GuiGraphicsExtractor graphics, Objective objective, Operation<Void> game) {
        if (!Sidebar.draw(graphics, getFont(), objective)) game.call(graphics, objective);
    }
}
