package ee.vance.antimatter.mixin.terrain;

import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import ee.vance.antimatter.modern.GlCard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Which picture is being drawn (Occlusion looks at its depth). */
@Mixin(GlCommandEncoder.class)
abstract class GlPassMixin {
    @Inject(method = "createRenderPass", at = @At("HEAD"))
    private void antimatter$pass(RenderPassDescriptor d, CallbackInfoReturnable<RenderPassBackend> ci) {
        GlCard.drawing(d);
    }
}
