package ee.vance.antimatter.mixin.seclists;

import ee.vance.antimatter.modern.Ready;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A chunk got its light, or lost it. */
@Mixin(LevelLightEngine.class)
abstract class LightOnMixin {
    @Inject(method = "setLightEnabled", at = @At("RETURN"))
    private void antimatter$light(CallbackInfo ci) {
        Ready.change();
    }
}
