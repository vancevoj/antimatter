package ee.vance.antimatter.mixin.opengl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import ee.vance.antimatter.modern.Waits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Measures how long a frame waits for the graphics card (Waits). */
@Mixin(GlCommandEncoder.class)
abstract class GlWaitMixin {
    @WrapOperation(method = "submit", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlCommandEncoder;awaitSubmit(JJ)Z"))
    private boolean antimatter$wait(GlCommandEncoder self, long submit, long timeout, Operation<Boolean> original) {
        long t = System.nanoTime();
        boolean done = original.call(self, submit, timeout);
        Waits.add(t);
        return done;
    }
}
