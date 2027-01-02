package rip.antimatter.mixin.instant;

import com.mojang.blaze3d.platform.NativeLibrariesBootstrap;
import rip.antimatter.start.StartAhead;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The library folder and the Vulkan loader are set up once, by whoever comes first. */
@Mixin(NativeLibrariesBootstrap.class)
abstract class NativesStartMixin {
    @Inject(method = "configureLWJGLLibraryPath", at = @At("HEAD"), cancellable = true)
    private static void antimatter$path(CallbackInfo ci) {
        StartAhead.place();
        ci.cancel();
    }

    /** A loading screen next to other mods opens before the native library check in main. */
    @Inject(method = "isVulkanLoaderAvailable", at = @At("HEAD"), cancellable = true)
    private static void antimatter$available(CallbackInfoReturnable<Boolean> ci) {
        if (rip.antimatter.start.Start.on()) ci.setReturnValue(StartAhead.vulkan());
    }

    @Inject(method = "tryLoadingVulkan", at = @At("HEAD"), cancellable = true)
    private static void antimatter$vulkan(CallbackInfoReturnable<Boolean> ci) {
        ci.setReturnValue(StartAhead.vulkan());
    }
}
