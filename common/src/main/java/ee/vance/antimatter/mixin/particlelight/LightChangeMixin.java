package ee.vance.antimatter.mixin.particlelight;

import ee.vance.antimatter.modern.ParticleSheet;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A block or its light changed: particles look at their light again before the next tick. */
@Mixin(LevelExtractor.class)
abstract class LightChangeMixin {
    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"))
    private void antimatter$changed(int x, int y, int z, boolean player, CallbackInfo ci) {
        ParticleSheet.lightChanged();
    }
}
