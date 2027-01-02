package rip.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import com.mojang.renderpearl.api.device.GpuBackend;
import rip.antimatter.start.Start;
import rip.antimatter.start.StartHand;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_Event;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game's window object is made for the window that is open already: nothing is created, moved or resized. */
@Mixin(Window.class)
abstract class WindowStartMixin {
    @WrapOperation(method = "createWindow", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuBackend;createWindow(Ljava/lang/String;IIJ)J"))
    private long antimatter$open(GpuBackend backend, String title, int width, int height, long flags, Operation<Long> own) {
        long w = Start.window(backend);
        return w != 0 ? w : own.call(backend, title, width, height, flags);
    }

    @WrapOperation(method = "<init>(Lcom/mojang/blaze3d/platform/WindowEventHandler;Lcom/mojang/blaze3d/platform/DisplayData;Ljava/lang/String;ZLjava/lang/String;Lcom/mojang/blaze3d/platform/MonitorManager;Lcom/mojang/renderpearl/api/device/GpuBackend;I)V", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;setMode()V"))
    private void antimatter$adopt(Window w, Operation<Void> own) {
        if (!StartHand.adopt(w)) own.call(w);
    }

    /**
     * With OpenGL the game makes hidden windows of 320 by 480 to start the driver. What the system says about their size comes to this window
     * too, and here nothing comes after it that would put it right: this window has its size already.
     */
    @Inject(method = "handleEvent", at = @At("HEAD"), cancellable = true)
    private void antimatter$others(SDL_Event event, CallbackInfo ci) {
        Window w = (Window) (Object) this;
        if (event.type() >= SDLEvents.SDL_EVENT_WINDOW_FIRST && event.type() <= SDLEvents.SDL_EVENT_WINDOW_LAST && StartHand.adopted(w) && event.window().windowID() != SDLVideo.SDL_GetWindowID(w.handle())) ci.cancel();
    }
}
