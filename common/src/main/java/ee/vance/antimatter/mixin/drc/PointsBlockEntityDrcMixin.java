package ee.vance.antimatter.mixin.drc;

import ee.vance.antimatter.drc.Drc;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Present point before each block entity is drawn (works under Sodium too: it calls the same dispatcher). */
@Mixin(BlockEntityRenderDispatcher.class)
abstract class PointsBlockEntityDrcMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void antimatter$drcPoint(CallbackInfo ci) {
        Drc.point();
    }
}
