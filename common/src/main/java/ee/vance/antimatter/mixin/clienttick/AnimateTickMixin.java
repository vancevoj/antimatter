package ee.vance.antimatter.mixin.clienttick;

import ee.vance.antimatter.modern.AnimateTick;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Places around the player that cannot show anything are passed over. */
@Mixin(ClientLevel.class)
abstract class AnimateTickMixin {
    @Shadow
    private Block getMarkerParticleTarget() {
        throw new AssertionError();
    }

    @Inject(method = "animateTick", at = @At("HEAD"), cancellable = true)
    private void antimatter$places(int x, int y, int z, CallbackInfo ci) {
        if (AnimateTick.run((ClientLevel) (Object) this, x, y, z, getMarkerParticleTarget())) ci.cancel();
    }
}
