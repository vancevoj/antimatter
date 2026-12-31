package ee.vance.antimatter.mixin.rendercore;

import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.rendercore.Submit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every immediate draw with a shader ends here (after the public drawWithShader, whose head other features use as
 * their flush point): the render core's submission path draws it, or vanilla's body does.
 */
@Mixin(value = BufferUploader.class, remap = false)
public abstract class UploaderCoreMixin {
    @Inject(method = "_drawWithShader", at = @At("HEAD"), cancellable = true)
    private static void antimatter$submit(MeshData mesh, CallbackInfo ci) {
        if (Feature.RENDER_CORE.on() && Submit.draw(mesh)) {
            ci.cancel();
        }
    }
}
