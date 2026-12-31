package ee.vance.antimatter.mixin.instant;

import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Screen.class)
public interface ScreenTooltipAccess {
    @Invoker("clearTooltipForNextRenderPass")
    void antimatter$clearTooltip();
}
