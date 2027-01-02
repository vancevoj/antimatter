package rip.antimatter.mixin.menu;

import rip.antimatter.early.LoadingWindow;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SimpleReloadableResourceManager.class)
abstract class ReloadMixin {
    @Inject(method = "registerReloadListener", at = @At("RETURN"))
    private void am$registered(CallbackInfo ci) { LoadingWindow.bootStep(); }

    @Inject(method = "reloadResources", at = @At("HEAD"))
    private void am$before(CallbackInfo ci) { LoadingWindow.begin(); }

    @Inject(method = "notifyReloadListeners", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/resources/IResourceManagerReloadListener;onResourceManagerReload(Lnet/minecraft/client/resources/IResourceManager;)V"))
    private void am$listener(CallbackInfo ci) { LoadingWindow.next(); }

    @Inject(method = "reloadResources", at = @At("RETURN"))
    private void am$after(CallbackInfo ci) { LoadingWindow.finish(); }
}
