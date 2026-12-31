package ee.vance.antimatter.mixin.opengl;

import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import ee.vance.antimatter.modern.GlLean;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The texture through which shaders read a buffer goes with it. */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlBuffer$Direct")
abstract class GlBufferMixin extends GlBuffer {
    private GlBufferMixin(GlDevice device, int usage, long size, int handle, boolean persistent) {
        super(device, usage, size, handle, persistent);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$list(CallbackInfo ci) {
        if (antimatter$list != 0) GlLean.closed(device.stateManager(), this);
    }
}
