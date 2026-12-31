package ee.vance.antimatter.mixin.rendercore;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.rendercore.FastShader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A texture parameter set anywhere but in AbstractTexture.setFilter: every remembered filter is forgotten. */
@Mixin(value = GlStateManager.class, remap = false)
public abstract class TexParamCoreMixin {
    // A bare method name can select just the float overload. Sprite uploads use the integer overload and
    // can change the block atlas filter in the middle of a frame, between two identical item render types.
    // Keep separate handlers so the hook audit can detect either missing overload independently.
    @Inject(method = "_texParameter(III)V", at = @At("HEAD"))
    private static void antimatter$texParamInt(CallbackInfo ci) {
        antimatter$forgetFilter();
    }

    @Inject(method = "_texParameter(IIF)V", at = @At("HEAD"))
    private static void antimatter$texParamFloat(CallbackInfo ci) {
        antimatter$forgetFilter();
    }

    @Inject(method = {"_texImage2D", "_deleteTexture", "_deleteTextures"}, at = @At("HEAD"))
    private static void antimatter$texStorage(CallbackInfo ci) {
        antimatter$forgetFilter();
    }

    @Unique
    private static void antimatter$forgetFilter() {
        if (!FastShader.inSetFilter) {
            FastShader.textureParamGen++;
        }
    }
}
