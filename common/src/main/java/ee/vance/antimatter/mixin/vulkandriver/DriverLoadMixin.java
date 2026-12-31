package ee.vance.antimatter.mixin.vulkandriver;

import com.mojang.renderpearl.backend.opengl.GlBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanBackend;
import ee.vance.antimatter.modern.DriverLists;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The last moment at which a driver can still be told something: it reads its settings when the game opens it. */
@Mixin({VulkanBackend.class, GlBackend.class})
abstract class DriverLoadMixin {
    @Inject(method = "loadLibrary", at = @At("HEAD"))
    private void antimatter$settings(CallbackInfo ci) {
        DriverLists.beforeDriver();
    }
}
