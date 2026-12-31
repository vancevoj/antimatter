package ee.vance.antimatter.plain.mixin;

import ee.vance.antimatter.plain.PlainHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.neoforged.neoforge.client.event.*;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Shadow @Final private ReloadableResourceManager resourceManager;

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "<init>", at = @At(value = "NEW", target = "(Ljava/lang/String;)Lnet/minecraft/client/resources/language/LanguageManager;"))
    private net.minecraft.client.resources.language.LanguageManager antimatter$start(String code, com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.minecraft.client.resources.language.LanguageManager> original) {
        PlainHooks.start();
        return original.call(code);
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/ReloadableResourceManager;createReload(Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Ljava/util/List;)Lnet/minecraft/server/packs/resources/ReloadInstance;"))
    private net.minecraft.server.packs.resources.ReloadInstance antimatter$listeners(ReloadableResourceManager self, java.util.concurrent.Executor prepare, java.util.concurrent.Executor apply, java.util.concurrent.CompletableFuture<net.minecraft.util.Unit> before, java.util.List<net.minecraft.server.packs.PackResources> packs, com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.minecraft.server.packs.resources.ReloadInstance> original) {
        PlainHooks.SETUP.post(new RegisterClientReloadListenersEvent(resourceManager));
        return original.call(self, prepare, apply, before, packs);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$started(CallbackInfo ci) { PlainHooks.started(); }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(FJZ)V"))
    private void antimatter$frame(boolean level, CallbackInfo ci) { PlainHooks.post(new RenderFrameEvent.Pre(((Minecraft) (Object) this).getTimer())); }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(FJZ)V", shift = At.Shift.AFTER))
    private void antimatter$framed(boolean level, CallbackInfo ci) { PlainHooks.post(new RenderFrameEvent.Post(((Minecraft) (Object) this).getTimer())); }

    @Inject(method = "tick", at = @At("HEAD"))
    private void antimatter$tick(CallbackInfo ci) { PlainHooks.post(new ClientTickEvent.Pre()); }

    @Inject(method = "tick", at = @At("RETURN"))
    private void antimatter$ticked(CallbackInfo ci) { PlainHooks.post(new ClientTickEvent.Post()); }

    @Inject(method = "clearLevel(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"))
    private void antimatter$leave(Screen next, CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.player != null) PlainHooks.post(new ClientPlayerNetworkEvent.LoggingOut(mc.gameMode, mc.player, mc.player.connection.getConnection()));
    }
}
