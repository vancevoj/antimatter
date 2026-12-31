package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.start.StartHand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clicks and the wheel on the early title and its menus while the game loads. */
@Mixin(MouseHandler.class)
abstract class MouseStartMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private double xpos;
    @Shadow private double ypos;

    @Inject(method = "onButton", at = @At("HEAD"))
    private void antimatter$click(long window, MouseButtonInfo button, int action, CallbackInfo ci) {
        StartHand.button(minecraft, button.button(), action == 1, xpos, ypos);
    }

    @Inject(method = "onScroll", at = @At("HEAD"))
    private void antimatter$wheel(long window, double x, double y, CallbackInfo ci) {
        StartHand.wheel(minecraft, y);
    }
}
