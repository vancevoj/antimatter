package ee.vance.antimatter.mixin.opengl;

import com.mojang.renderpearl.backend.opengl.GlProgram;
import ee.vance.antimatter.modern.GlLean;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A program is made or thrown away: which one is in use has to be said again. */
@Mixin(GlProgram.class)
abstract class GlProgramMixin {
    @Inject(method = {"setupBindGroupLayouts", "close"}, at = @At("RETURN"))
    private void antimatter$other(CallbackInfo ci) {
        GlLean.program(-1);
    }
}
