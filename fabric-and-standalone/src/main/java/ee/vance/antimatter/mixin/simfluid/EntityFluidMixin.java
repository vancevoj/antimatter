package ee.vance.antimatter.mixin.simfluid;

import ee.vance.antimatter.sim.FluidScan;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep the unloaded-chunk exit. A dry scan still writes the zero height for this tag. */
@Mixin(Entity.class)
public abstract class EntityFluidMixin {
    @Shadow
    protected it.unimi.dsi.fastutil.objects.Object2DoubleMap<TagKey<Fluid>> fluidHeight;

    @Inject(method = "updateFluidHeightAndDoFluidPushing", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"),
            cancellable = true)
    private void am$skip(TagKey<Fluid> tag, double motion, CallbackInfoReturnable<Boolean> ci) {
        if ((tag == FluidTags.WATER || tag == FluidTags.LAVA) && !Fluids.EMPTY.defaultFluidState().is(tag)
                && FluidScan.dry((Entity) (Object) this)) {
            this.fluidHeight.put(tag, 0.0);
            ci.setReturnValue(false);
        }
    }
}
