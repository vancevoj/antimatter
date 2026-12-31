package ee.vance.antimatter.mixin.crowd;

import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import ee.vance.antimatter.modern.Crowd;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The graphics card belongs to the render thread. An entity that wants something new there (a picture nobody made yet)
 * while another core looks after it goes back to the game thread. OpenGL would end the game, Vulkan would mix two
 * threads' commands.
 */
@Mixin(FrontendGpuDevice.class)
abstract class AwayDeviceMixin {
    @Inject(method = {"createCommandEncoder", "createSampler", "createTexture*", "createTextureView*", "createBuffer*"}, at = @At("HEAD"))
    private void antimatter$home(CallbackInfoReturnable<?> ci) {
        Crowd.home();
    }
}
