package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.PanoramaRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(TitleScreen.class)
abstract class TitleStart {
    @Shadow @Final @Mutable private boolean fading;
    @Shadow @Final private PanoramaRenderer panorama;
    @Shadow private SplashRenderer splash;

    @Inject(method = "init", at = @At("HEAD"))
    private void antimatter$firstTitle(CallbackInfo ci) {
        String text = InstantWindow.titleSplash();
        if (text == null) return;
        if (splash == null && !text.isEmpty()) splash = new SplashRenderer(text);
        ((PanoramaAccess) panorama).antimatter$startAngle(InstantWindow.titleSpin());
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$shown(CallbackInfo ci) {
        if (InstantWindow.showing() && InstantWindow.frames() > 0) fading = false;
    }
}
