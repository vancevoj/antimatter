package rip.antimatter.mixin.menu;

import rip.antimatter.core.Config;
import rip.antimatter.early.Instant;
import rip.antimatter.early.LoadingWindow;
import rip.antimatter.early.Monitor;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.DisplayMode;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class LoadingMixin {
    @Unique private boolean am$ready;
    @Shadow private boolean fullscreen;

    // LWJGL 2 destroys the native window on every setDisplayMode call, even
    // for an identical mode. The initial mode belongs to the startup window.
    // Later in-game resolution and fullscreen changes still belong to Minecraft.
    @Redirect(method = "setInitialDisplayMode", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/Display;setDisplayMode(Lorg/lwjgl/opengl/DisplayMode;)V", remap = false))
    private void am$initialMode(DisplayMode mode) throws org.lwjgl.LWJGLException {
        if (!Instant.reuse()) {
            org.lwjgl.opengl.Display.setDisplayMode(mode);
            return;
        }
        Minecraft game = (Minecraft) (Object) this;
        game.displayWidth = Math.max(1, org.lwjgl.opengl.Display.getWidth());
        game.displayHeight = Math.max(1, org.lwjgl.opengl.Display.getHeight());
        fullscreen = org.lwjgl.opengl.Display.isFullscreen();
    }

    @Inject(method = "startGame", at = @At("HEAD"))
    private void am$takeWindow(CallbackInfo ci) { Instant.acquire(); }

    @Inject(method = "displayGuiScreen", at = @At("HEAD"))
    private void am$pendingInput(CallbackInfo ci) {
        if (!am$ready) Instant.pendingInput();
    }

    @Inject(method = "createDisplay", at = @At("HEAD"), cancellable = true)
    private void am$reuseWindow(CallbackInfo ci) {
        if (Instant.reuse()) ci.cancel();
    }

    @Inject(method = "drawSplashScreen", at = @At("HEAD"), cancellable = true)
    private void am$picture(CallbackInfo ci) {
        if (Instant.pulse(.3f)) ci.cancel();
    }

    @Inject(method = "runGameLoop", at = @At("HEAD"))
    private void am$handOver(CallbackInfo ci) {
        if (!am$ready) {
            am$ready = true;
            LoadingWindow.game((Minecraft) (Object) this);
        }
    }

    @Inject(method = "updateDisplay", at = @At("HEAD"))
    private void am$fade(CallbackInfo ci) { LoadingWindow.frame(); }

    @ModifyArg(method = "updateDisplayMode", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/Display;setDisplayMode(Lorg/lwjgl/opengl/DisplayMode;)V", remap = false))
    private DisplayMode am$resolution(DisplayMode choice) { return Monitor.choose(Config.text("resolution", ""), choice); }
}
