package rip.antimatter.plain.mixin;

import rip.antimatter.frame.FrameHooks;
import rip.antimatter.plain.PlainHooks;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Shadow @Final public java.io.File gameDirectory;
    @Shadow @Final private ReloadableResourceManager resourceManager;
    @Shadow @Final private DeltaTracker.Timer deltaTracker;

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;save()V", ordinal = 0))
    private void antimatter$keys(CallbackInfo ci) {
        PlainHooks.readKeys(gameDirectory.toPath().resolve("options.txt"));
    }

    @Inject(method = "<init>", at = @At(value = "NEW", target = "net/minecraft/client/resources/language/LanguageManager"))
    private void antimatter$start(CallbackInfo ci) {
        PlainHooks.start();
    }

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/ReloadableResourceManager;createReload(Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Ljava/util/List;)Lnet/minecraft/server/packs/resources/ReloadInstance;"))
    private void antimatter$listeners(CallbackInfo ci) {
        PlainHooks.SETUP.post(new RegisterClientReloadListenersEvent(resourceManager));
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$started(CallbackInfo ci) {
        PlainHooks.started();
    }

    @Inject(method = "runTick", at = @At("HEAD"))
    private void antimatter$begin(boolean advance, CallbackInfo ci) {
        FrameHooks.begin();
        PlainHooks.post(new RenderFrameEvent.Pre(deltaTracker));
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;updateDisplay(Lcom/mojang/blaze3d/TracyFrameCapture;)V"))
    private void antimatter$submit(boolean advance, CallbackInfo ci) {
        FrameHooks.submit();
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lcom/mojang/blaze3d/platform/Window;updateDisplay(Lcom/mojang/blaze3d/TracyFrameCapture;)V"))
    private void antimatter$present(boolean advance, CallbackInfo ci) {
        FrameHooks.present();
    }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void antimatter$framed(boolean advance, CallbackInfo ci) {
        PlainHooks.post(new RenderFrameEvent.Post(deltaTracker));
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void antimatter$tick(CallbackInfo ci) {
        PlainHooks.post(new ClientTickEvent.Pre());
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void antimatter$ticked(CallbackInfo ci) {
        PlainHooks.post(new ClientTickEvent.Post());
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"))
    private void antimatter$leave(Screen next, boolean keep, boolean sound, CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.player != null) PlainHooks.post(new ClientPlayerNetworkEvent.LoggingOut(mc.gameMode, mc.player, mc.player.connection.getConnection()));
    }
}
