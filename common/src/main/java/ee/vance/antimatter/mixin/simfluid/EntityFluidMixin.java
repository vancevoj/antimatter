package ee.vance.antimatter.mixin.simfluid;

import ee.vance.antimatter.sim.FluidScan;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * sim.entityFluid for plain Minecraft, which scans once per fluid kind (NeoForge scans once for all): no fluid in the
 * palettes under the entity means the scan would find nothing, store the height 0 and answer false.
 */
@Mixin(Entity.class)
public abstract class EntityFluidMixin {
    @Shadow
    protected it.unimi.dsi.fastutil.objects.Object2DoubleMap<TagKey<Fluid>> fluidHeight;

    @Shadow
    public abstract boolean touchingUnloadedChunk();

    @Inject(method = "updateFluidHeightAndDoFluidPushing", at = @At("HEAD"), cancellable = true)
    private void am$skip(TagKey<Fluid> tag, double motion, CallbackInfoReturnable<Boolean> ci) {
        Entity self = (Entity) (Object) this;
        if (FluidScan.ready() && !self.level().isClientSide && !this.touchingUnloadedChunk()
                && FluidScan.noFluidIn(self.level(), self.getBoundingBox())) {
            this.fluidHeight.put(tag, 0.0);
            ci.setReturnValue(false);
        }
    }
}
