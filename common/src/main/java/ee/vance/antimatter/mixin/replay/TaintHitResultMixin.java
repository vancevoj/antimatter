package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Sentinel: the exact crosshair point, keyed on the current crosshair target (phase 3). */
@Mixin(HitResult.class)
public abstract class TaintHitResultMixin {
    @ModifyReturnValue(require = 0, method = "getLocation", at = @At("RETURN"))
    private Vec3 antimatter$hitlocation(Vec3 v) {
        if (Taint.on) {
            Taint.read(Site.HIT_LOCATION, (Object) this, null, v);
        }
        return v;
    }
}
