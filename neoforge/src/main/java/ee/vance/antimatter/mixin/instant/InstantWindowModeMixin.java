package ee.vance.antimatter.mixin.instant;

import com.mojang.blaze3d.platform.Window;
import ee.vance.antimatter.boot.InstantHome;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game's window takes over the early one. Without a --fullscreen argument it first sets the windowed size (the
 * launcher's, in the middle of the screen) and goes fullscreen from options.txt only after every mod has loaded: an
 * early window that was fullscreen shrank for those seconds. It now starts as the early one is, and switches at once
 * while the early screens are up (the game itself does so with its next frame, and draws none before the mods are there).
 */
@Mixin(Window.class)
public abstract class InstantWindowModeMixin implements InstantHome.WindowSwitch {
    @Shadow
    @Final
    private long window;
    @Shadow
    private boolean fullscreen;
    @Shadow
    private boolean actuallyFullscreen;

    @Shadow
    private void setMode() {
    }

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;setMode()V"), require = 0)
    private void antimatter$keepEarlyFullscreen(CallbackInfo ci) {
        Boolean early = InstantHome.earlyFullscreen(this.window);
        if (early != null) {
            this.fullscreen = early;
            this.actuallyFullscreen = early;
        }
    }

    @Override
    public void antimatter$switchNow() {
        if (this.fullscreen != this.actuallyFullscreen) {
            setMode();
            this.actuallyFullscreen = this.fullscreen;
        }
    }
}
