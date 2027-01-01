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

    @Unique private boolean antimatter$finished;

    @Inject(method = "loadTopLevel", at = @At("HEAD"))
    private void antimatter$begin(CallbackInfo ci) {
        if (antimatter$scope == null && !antimatter$finished) antimatter$scope = ModelPredicates.open();
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$release(CallbackInfo ci) {
        antimatter$finished = true;
        if (antimatter$scope != null) {
            antimatter$scope.close();
            antimatter$scope = null;
        }
    }
}
