package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/** Sentinel: a targeted entity, keyed on the current crosshair target. */
@Mixin(EntityHitResult.class)
public abstract class TaintEntityHitResultMixin {
    @ModifyReturnValue(require = 0, method = "getEntity", at = @At("RETURN"))
    private Entity antimatter$hitentity(Entity v) {
        if (Taint.on) {
            Taint.read(Site.HIT_ENTITY, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getType", at = @At("RETURN"))
    private HitResult.Type antimatter$entityhittype(HitResult.Type v) {
        if (Taint.on) {
            Taint.read(Site.HIT_TYPE, (Object) this, null, v);
        }
        return v;
    }
}
