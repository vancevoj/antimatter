package ee.vance.antimatter.mixin.crowd;

import ee.vance.antimatter.crowd.Crowd;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class DispatcherCrowdMixin {
    @Inject(method = "onResourceManagerReload", at = @At("TAIL"))
    private void antimatter$newRenderers(ResourceManager resources, CallbackInfo ci) {
        Crowd.reloaded((EntityRenderDispatcher) (Object) this);
    }
}
