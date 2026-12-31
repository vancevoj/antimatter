package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shapes of entities (a player in a menu) belong to the second part of the first load. */
@Mixin(Minecraft.class)
abstract class EntityModelsNeedMixin {
    @Inject(method = "getEntityModels", at = @At("HEAD"))
    private void antimatter$need(CallbackInfoReturnable<?> cir) {
        FirstLoad.need();
    }
}
