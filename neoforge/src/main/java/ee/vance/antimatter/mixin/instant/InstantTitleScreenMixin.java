package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import org.jetbrains.annotations.Nullable;

/** The title screen after the instant home screen: same splash line, no fade (it is already on screen). */
@Mixin(TitleScreen.class)
public abstract class InstantTitleScreenMixin {
    @Shadow
    @Nullable
    private SplashRenderer splash;

    @ModifyVariable(method = "<init>(ZLnet/minecraft/client/gui/components/LogoRenderer;)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static boolean antimatter$noFadeAfterInstant(boolean fading) {
        return fading && !InstantHome.titleWithoutFade();
    }

    /** What each button does, read from its vanilla text key before a menu mod relabels it (recordings keep it). */
    @Inject(method = "init", at = @At("TAIL"))
    private void antimatter$buttonActions(CallbackInfo ci) {
        InstantHome.noteTitleButtons((net.minecraft.client.gui.screens.Screen) (Object) this);
    }

    @Inject(method = "init", at = @At("HEAD"))
    private void antimatter$sameSplash(CallbackInfo ci) {
        if (this.splash == null) {
            String forced = InstantHome.takeSplash();
            if (forced != null) {
                this.splash = new SplashRenderer(forced);
            }
        }
    }
}
