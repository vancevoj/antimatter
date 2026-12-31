package ee.vance.antimatter.mixin.replay;

import ee.vance.antimatter.modern.Resting;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** New renderers, textures and models: nothing that was kept is right any more. */
@Mixin(BlockEntityRenderDispatcher.class)
abstract class DispatcherRestingMixin {
    @Inject(method = "onResourceManagerReload", at = @At("RETURN"))
    private void antimatter$reloaded(CallbackInfo ci) {
        Resting.reloaded((BlockEntityRenderDispatcher) (Object) this);
    }
}
