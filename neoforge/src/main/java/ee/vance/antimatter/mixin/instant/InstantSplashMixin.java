package ee.vance.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.SplashRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the splash text's draws and records its placement and clock. */
@Mixin(SplashRenderer.class)
public abstract class InstantSplashMixin {
    @Shadow
    @Final
    private String splash;

    @Inject(method = "render", at = @At("HEAD"))
    private void antimatter$start(GuiGraphics g, int screenWidth, Font font, int color, CallbackInfo ci) {
        InstantHome.splashStart(g.pose().last().pose(), screenWidth, font.width(this.splash), color, this.splash);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void antimatter$end(GuiGraphics g, int screenWidth, Font font, int color, CallbackInfo ci) {
        InstantHome.splashEnd();
    }

    @ModifyExpressionValue(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;getMillis()J"))
    private long antimatter$millis(long millis) {
        return InstantHome.splashMillis(millis);
    }
}
