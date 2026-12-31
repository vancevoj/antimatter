package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** The second part of the first load runs between the frames; other reloads and the end of the game wait for it or end it (see {@link FirstLoad}). */
@Mixin(Minecraft.class)
abstract class MinecraftSplitMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void antimatter$rest(boolean advance, CallbackInfo ci) {
        FirstLoad.frame((Minecraft) (Object) this);
    }

    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/FramerateLimiter;limitDisplayFPS(I)V"))
    private void antimatter$idle(int limit, Operation<Void> own) {
        if (!FirstLoad.idle((Minecraft) (Object) this, limit)) own.call(limit);
    }

    @Inject(method = "reloadResourcePacks(ZLnet/minecraft/client/GameLoadCookie;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"))
    private void antimatter$reload(CallbackInfoReturnable<CompletableFuture<Void>> cir, @Local(argsOnly = true) boolean recovery) {
        FirstLoad.reload(recovery);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$close(CallbackInfo ci) {
        FirstLoad.close();
    }
}
