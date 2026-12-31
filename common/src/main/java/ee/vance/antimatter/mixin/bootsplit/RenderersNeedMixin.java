package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Renderers belong to the second part of the first load. */
@Mixin({EntityRenderDispatcher.class, BlockEntityRenderDispatcher.class})
abstract class RenderersNeedMixin {
    @Inject(method = "getRenderer*", at = @At("HEAD"))
    private void antimatter$need(CallbackInfoReturnable<?> cir) {
        FirstLoad.need();
    }
}
