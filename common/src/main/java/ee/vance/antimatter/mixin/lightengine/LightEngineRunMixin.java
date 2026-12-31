package ee.vance.antimatter.mixin.lightengine;

import ee.vance.antimatter.light.LightEngines;
import ee.vance.antimatter.light.LightRun;
import ee.vance.antimatter.light.RunHolder;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * One light run (light.engine): the node checks and both queues go through the new engine, then vanilla's own
 * publishing steps run unchanged (chunk cache reset, queued sections, map swap and remesh notices). Idle runs and
 * engines the new one does not cover take vanilla's code.
 */
@Mixin(LightEngine.class)
public abstract class LightEngineRunMixin implements RunHolder {
    @Unique
    private LightRun antimatter$run;
    @Unique
    private boolean antimatter$noRun;

    @Override
    public LightRun antimatter$run() {
        LightRun run = this.antimatter$run;
        if (run == null && !this.antimatter$noRun) {
            run = LightEngines.create((LightEngine<?, ?>) (Object) this);
            this.antimatter$run = run;
            this.antimatter$noRun = run == null;
        }
        return run;
    }

    @Inject(method = "runLightUpdates", at = @At("HEAD"), cancellable = true)
    private void antimatter$runLightUpdates(CallbackInfoReturnable<Integer> cir) {
        LightRun run = this.antimatter$run();
        if (run == null || !run.active() || !run.hasWork()) {
            return;
        }
        int n = run.step(Long.MAX_VALUE);
        if (n >= 0) {
            cir.setReturnValue(n);
        } // FAILED: vanilla finishes what is left in the queues
    }
}
