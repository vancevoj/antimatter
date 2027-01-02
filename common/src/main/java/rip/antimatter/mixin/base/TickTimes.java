package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.probe.Ticks;

@Mixin(IntegratedServer.class)
abstract class TickTimes {
    @Inject(method="startServer",at=@At("HEAD"))
    private void am$start(CallbackInfoReturnable<Boolean> ci) { Ticks.reset(); }
    @Inject(method="tick",at=@At("HEAD"))
    private void am$before(CallbackInfo ci) {
        Ticks.start();
        rip.antimatter.bench.Bench.startScene((IntegratedServer)(Object)this);
    }
    @Inject(method="tick",at=@At("RETURN"))
    private void am$after(CallbackInfo ci) { Ticks.end(); }
}
