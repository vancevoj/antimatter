package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.probe.Timeline;

@Mixin(RenderGlobal.class)
abstract class LightUpdate {
    @Inject(method="notifyLightSet",at=@At("HEAD"),cancellable=true)
    private void am$changed(net.minecraft.util.math.BlockPos pos,CallbackInfo ci) {
        if (rip.antimatter.sim.Lighting.defer(pos)) ci.cancel();
        else Timeline.mesh();
    }
}
