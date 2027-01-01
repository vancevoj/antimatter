package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Minecraft;
import ee.vance.antimatter.boot.InstantDisplay;

@Mixin(Minecraft.class)
abstract class ClientStart {
    @Inject(method = "runTick", at = @At("RETURN"))
    private void antimatter$handOver(boolean tick, CallbackInfo ci) {
        InstantDisplay.frame((Minecraft)(Object)this);
    }
}
