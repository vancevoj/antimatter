package ee.vance.antimatter.mixin.crowd;

import ee.vance.antimatter.modern.Crowd;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** New renderers were made: the crowd needs new ones too. */
@Mixin(EntityRenderDispatcher.class)
public abstract class DispatcherCrowdMixin {
    @Inject(method = "onResourceManagerReload", at = @At("RETURN"))
    private void antimatter$reloaded(CallbackInfo ci) {
        Crowd.reloaded((EntityRenderDispatcher) (Object) this);
    }
}
