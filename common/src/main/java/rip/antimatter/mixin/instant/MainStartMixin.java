package rip.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.start.Start;
import rip.antimatter.start.StartLater;
import net.minecraft.client.main.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Steps that ran on other cores while the window opened are not done again. */
@Mixin(Main.class)
abstract class MainStartMixin {
    @Inject(method = "main", at = @At("HEAD"))
    private static void antimatter$follow(String[] args, CallbackInfo ci) {
        StartLater.run();
        Start.follow();
    }

    @WrapOperation(method = "main", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/NativeLibrariesBootstrap;loadLibraries()V"))
    private static void antimatter$natives(Operation<Void> own) {
        if (!Start.ranAhead()) own.call();
    }

    @WrapOperation(method = "main", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/datafix/DataFixers;optimize(Ljava/util/Set;)Ljava/util/concurrent/CompletableFuture;"))
    private static CompletableFuture<?> antimatter$fixers(Set<?> types, Operation<CompletableFuture<?>> own) {
        return Start.ranAhead() ? CompletableFuture.completedFuture(null) : own.call(types);
    }

    @WrapOperation(method = "main", at = @At(value = "INVOKE", target = "Lnet/minecraft/CrashReport;preload()V"))
    private static void antimatter$report(Operation<Void> own) {
        if (!Start.ranAhead()) own.call();
    }

    /** Not on NeoForge: it runs this step beside its window by itself. */
    @WrapOperation(method = "main", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/Bootstrap;bootStrap()V"), require = 0)
    private static void antimatter$boot(Operation<Void> own) {
        if (Start.ranAhead()) own.call();   // an error on the way comes out here, else this returns at once
        else Start.beside(own::call);
    }
}
