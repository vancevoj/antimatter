package ee.vance.antimatter.mixin.bootprobe;

import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldOpenFlows.class)
public abstract class WorldFlowMixin {
    @Inject(method = "openWorld", at = @At("HEAD"), require = 0)
    private void antimatter$open(String name, Runnable onFail, CallbackInfo ci) {
        ee.vance.antimatter.join.JoinProbe.beginLevel("join existing world " + name);
    }

    @Inject(method = "createFreshLevel", at = @At("HEAD"), require = 0)
    private void antimatter$fresh(CallbackInfo ci) {
        ee.vance.antimatter.join.JoinProbe.beginLevel("create world (direct)");
    }
}
