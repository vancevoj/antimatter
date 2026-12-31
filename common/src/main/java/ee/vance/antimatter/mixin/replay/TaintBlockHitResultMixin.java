package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Sentinel: the targeted block, keyed on the current crosshair target. */
@Mixin(BlockHitResult.class)
public abstract class TaintBlockHitResultMixin {
    @ModifyReturnValue(require = 0, method = "getBlockPos", at = @At("RETURN"))
    private BlockPos antimatter$hitblockpos(BlockPos v) {
        if (Taint.on) {
            Taint.read(Site.HIT_BLOCK_POS, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getDirection", at = @At("RETURN"))
    private Direction antimatter$hitdirection(Direction v) {
        if (Taint.on) {
            Taint.read(Site.HIT_DIRECTION, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getType", at = @At("RETURN"))
    private HitResult.Type antimatter$hittype(HitResult.Type v) {
        if (Taint.on) {
            Taint.read(Site.HIT_TYPE, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "isInside", at = @At("RETURN"))
    private boolean antimatter$hitinside(boolean v) {
        if (Taint.on) {
            Taint.read(Site.HIT_INSIDE, (Object) this, null, v);
        }
        return v;
    }
}
