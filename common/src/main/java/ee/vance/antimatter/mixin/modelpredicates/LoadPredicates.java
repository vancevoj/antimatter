package ee.vance.antimatter.mixin.modelpredicates;

import ee.vance.antimatter.boot.stage.ModelPredicates;
import net.minecraft.client.resources.model.ModelBakery;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelBakery.class)
abstract class LoadPredicates {
    @Unique private ModelPredicates antimatter$scope;

    @Inject(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/resources/model/ModelBakery;loadTopLevel(Lnet/minecraft/client/resources/model/ModelResourceLocation;)V", ordinal = 0))
    private void antimatter$begin(CallbackInfo ci) {
        antimatter$scope = ModelPredicates.open();
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$release(CallbackInfo ci) {
        if (antimatter$scope != null) {
            antimatter$scope.close();
            antimatter$scope = null;
        }
    }
}
