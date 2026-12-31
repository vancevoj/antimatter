package ee.vance.antimatter.mixin.siminside;

import ee.vance.antimatter.sim.InsideBlocks;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.sectionMask: an empty step is not emptied again (every entity, every tick, all kinds of effects). */
@Mixin(InsideBlockEffectApplier.StepBasedCollector.class)
public abstract class StepCollectorMixin implements InsideBlocks.Collector {
    @Unique
    private boolean am$pending;

    @Override
    public boolean am$pending() {
        return this.am$pending;
    }

    @Inject(method = {"apply", "runBefore", "runAfter"}, at = @At("HEAD"))
    private void am$added(CallbackInfo ci) {
        this.am$pending = true;
    }

    @Inject(method = "flushStep", at = @At("HEAD"), cancellable = true)
    private void am$flush(CallbackInfo ci) {
        if (!this.am$pending) ci.cancel();
        this.am$pending = false;
    }
}
