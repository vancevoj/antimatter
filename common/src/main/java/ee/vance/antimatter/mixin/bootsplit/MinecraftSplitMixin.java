package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.boot.BootState;
import ee.vance.antimatter.boot.Deferred;
import ee.vance.antimatter.boot.FinishingLoadScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** Drives the background load each frame and holds back what needs it. */
@Mixin(Minecraft.class)
public abstract class MinecraftSplitMixin {
    @Shadow
    public Screen screen;

    @Shadow
    public abstract void setScreen(Screen screen);

    @Inject(method = "runTick", at = @At("HEAD"))
    private void antimatter$drain(boolean renderLevel, CallbackInfo ci) {
        Deferred.frame();
    }

    /** Screens other than vanilla menus wait for the background load. */
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void antimatter$gateScreen(Screen next, CallbackInfo ci) {
        if (Deferred.pending() && !Deferred.safeScreen(next)) {
            ci.cancel();
            Screen parent = this.screen instanceof FinishingLoadScreen ? null : this.screen;
            setScreen(new FinishingLoadScreen(parent, () -> setScreen(next)));
        }
    }

    /**
     * Singleplayer: the server starts right away. The client connects once its server is ready (join overlap: its world
     * is held at the proven point until everything is loaded, see JoinGate), or once the background load is done.
     */
    @WrapOperation(method = "doWorldLoad", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/server/IntegratedServer;isReady()Z"))
    private boolean antimatter$serverReady(IntegratedServer server, Operation<Boolean> original) {
        boolean ready = original.call(server);
        if (!ready || !Deferred.pending() || ee.vance.antimatter.boot.JoinGate.connectEarly()) {
            return ready;
        }
        // Waiting here for the background load: vanilla's loop renders frames without running the game's tasks, and
        // a background listener may finish through them. The server is up, so they run now, as they would right after
        // this method in vanilla (and the client has not connected yet).
        Minecraft mc = (Minecraft) (Object) this;
        while (mc.pollTask()) {
        }
        return !Deferred.pending();
    }

    /** Resource reloads asked for during the background load run right after it. */
    @Inject(method = "reloadResourcePacks(ZLnet/minecraft/client/Minecraft$GameLoadCookie;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), cancellable = true)
    private void antimatter$gateReload(CallbackInfoReturnable<CompletableFuture<Void>> cir, @Local(argsOnly = true) boolean error) {
        if (Deferred.deferReload(error)) {
            cir.setReturnValue(Deferred.deferredReloadFuture());
        }
    }

    /**
     * A split reload on the menus: whoever waits on the reload future waits for all of it, as in vanilla. Always
     * wrapped, because mods may start the actual reload later (Moonlight regenerates its packs first); when the
     * future completes, any background part still running is waited for, otherwise it completes at once.
     */
    @Inject(method = "reloadResourcePacks(ZLnet/minecraft/client/Minecraft$GameLoadCookie;)Ljava/util/concurrent/CompletableFuture;", at = @At("RETURN"), cancellable = true)
    private void antimatter$wholeReload(CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        CompletableFuture<Void> f = cir.getReturnValue();
        if (f != null && f != Deferred.deferredReloadFuture()) {
            cir.setReturnValue(f.thenCompose(v -> Deferred.lateFuture()));
        }
    }

    /** A clean exit during the background load is not a failure. */
    @Inject(method = "destroy", at = @At("HEAD"))
    private void antimatter$exit(CallbackInfo ci) {
        if (Deferred.pending()) {
            BootState.clearPending();
        }
    }
}
