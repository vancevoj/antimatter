package ee.vance.antimatter.mixin.joinmesh;

import ee.vance.antimatter.join.JoinFirstView;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** First view begins whenever the game starts waiting for a new level (join, respawn, dimension change). */
@Mixin(ReceivingLevelScreen.class)
public abstract class ClientPacketListenerFirstViewMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$begin(CallbackInfo ci) { JoinFirstView.begin(); }
}
