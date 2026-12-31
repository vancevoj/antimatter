package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.client.resources.model.ModelManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Models belong to the second part of the first load. */
@Mixin(ModelManager.class)
abstract class ModelManagerNeedMixin {
    @Inject(method = {"getItemModel", "getItemProperties", "getBlockStateModelSet", "getBlockModelSet", "getFluidStateModelSet"}, at = @At("HEAD"))
    private void antimatter$need(CallbackInfoReturnable<?> cir) {
        FirstLoad.need();
    }
}
