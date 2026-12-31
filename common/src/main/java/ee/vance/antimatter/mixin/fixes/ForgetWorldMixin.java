package ee.vance.antimatter.mixin.fixes;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.Crowd;
import ee.vance.antimatter.modern.MovingBlocks;
import ee.vance.antimatter.modern.SectionDraws;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The world that was drawn is left: what we keep of it goes with it, whichever of the features are on. */
@Mixin(LevelExtractor.class)
abstract class ForgetWorldMixin {
    @Inject(method = "setLevel", at = @At("HEAD"))
    private void antimatter$left(ClientLevel level, CallbackInfo ci) {
        if (Feature.CROWD.onAtStart()) Crowd.forget();
        SectionDraws.forget();
        MovingBlocks.forget();
    }
}
