package ee.vance.antimatter.mixin.simfluid;

import ee.vance.antimatter.sim.FluidScan;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.entityFluid: skip the per tick fluid scan where no section palette under the entity holds a fluid. */
@Mixin(Entity.class)
public abstract class EntityFluidMixin {
    @Shadow
    public abstract boolean touchingUnloadedChunk();

    @Shadow
    public abstract boolean isPushedByFluid();

    @Inject(method = "updateFluidHeightAndDoFluidPushing()V", at = @At("HEAD"), cancellable = true)
    private void am$skip(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (FluidScan.ready() && !self.level().isClientSide && !this.touchingUnloadedChunk()
                && FluidScan.noFluidIn(self.level(), self.getBoundingBox())) {
            // Vanilla computes this before its loop; keep the call in case an override has a side effect.
            this.isPushedByFluid();
            ci.cancel();
        }
    }
}
