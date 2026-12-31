package ee.vance.antimatter.mixin.crowd;

import ee.vance.antimatter.modern.Crowd;
import net.minecraft.client.model.Model;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A model knows which core may pose it, and what it is posed for right now. */
@Mixin(Model.class)
public abstract class ModelCrowdMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$owner(CallbackInfo ci) {
        ((Model<?>) (Object) this).antimatter$owner = Crowd.owner();
    }

    @Inject(method = "resetPose", at = @At("HEAD"))
    private void antimatter$unposed(CallbackInfo ci) {
        ((Model<?>) (Object) this).antimatter$posed = null;
    }
}
