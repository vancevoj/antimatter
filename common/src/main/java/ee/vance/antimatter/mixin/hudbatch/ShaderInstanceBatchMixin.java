package ee.vance.antimatter.mixin.hudbatch;

import ee.vance.antimatter.hud.SpriteBatch;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Another shader about to upload its uniforms and bind its samplers: the queued sprites first (same program or not). */
@Mixin(ShaderInstance.class)
public abstract class ShaderInstanceBatchMixin {
    @Inject(method = "apply", at = @At("HEAD"))
    private void antimatter$otherShader(CallbackInfo ci) {
        SpriteBatch.flush();
    }
}
