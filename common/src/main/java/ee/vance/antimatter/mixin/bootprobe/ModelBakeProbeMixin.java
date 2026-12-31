package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.BootClock;
import net.minecraft.client.resources.model.ModelBakery;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Boot timeline marks for the serial model chain: blockstates and parents resolved, then every model baked. */
@Mixin(ModelBakery.class)
public abstract class ModelBakeProbeMixin {
    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/model/BlockStateModelLoader;loadAllBlockStates()V"), require = 0)
    private void antimatter$bakery(CallbackInfo ci) {
        BootClock.mark("models.resolve");
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void antimatter$bakeryEnd(CallbackInfo ci) {
        BootClock.mark("models.resolve.end");
    }

    @Inject(method = "bakeModels", at = @At("HEAD"), require = 0)
    private void antimatter$bake(CallbackInfo ci) {
        BootClock.mark("models.bake");
    }

    @Inject(method = "bakeModels", at = @At("RETURN"), require = 0)
    private void antimatter$bakeEnd(CallbackInfo ci) {
        BootClock.mark("models.bake.end");
    }
}
