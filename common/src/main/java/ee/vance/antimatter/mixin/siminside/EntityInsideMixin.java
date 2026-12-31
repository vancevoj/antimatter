package ee.vance.antimatter.mixin.siminside;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.sim.InsideBlocks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** sim.sectionMask: the walk through the blocks an entity touches, left out where no block reacts; the wall test without a stream. */
@Mixin(Entity.class)
public abstract class EntityInsideMixin {
    @Shadow
    private Vec3 position;
    @Shadow
    public boolean noPhysics;

    @Shadow
    protected abstract AABB makeBoundingBox(Vec3 position);

    @Inject(method = "checkInsideBlocks(Ljava/util/List;Lnet/minecraft/world/entity/InsideBlockEffectApplier$StepBasedCollector;)V", at = @At("HEAD"), cancellable = true)
    private void am$inside(List<Entity.Movement> movements, InsideBlockEffectApplier.StepBasedCollector collector, CallbackInfo ci) {
        if (InsideBlocks.nothing((Entity) (Object) this, movements, (InsideBlocks.Collector) collector, this.makeBoundingBox(this.position))) ci.cancel();
    }

    @Inject(method = "isInWall", at = @At("HEAD"), cancellable = true)
    private void am$wall(CallbackInfoReturnable<Boolean> cir) {
        if (!this.noPhysics && Feature.SIM_SECTION_MASK.on()) cir.setReturnValue(InsideBlocks.inWall((Entity) (Object) this));
    }
}
