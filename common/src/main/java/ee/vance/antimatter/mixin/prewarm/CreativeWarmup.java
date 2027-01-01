package ee.vance.antimatter.mixin.prewarm;

import ee.vance.antimatter.gui.Prewarm;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ReceivingLevelScreen.class)
abstract class CreativeWarmup {
    @Inject(method = "render", at = @At("RETURN"))
    private void antimatter$tabs(CallbackInfo ci) {
        Prewarm.loaded();
    }
}
