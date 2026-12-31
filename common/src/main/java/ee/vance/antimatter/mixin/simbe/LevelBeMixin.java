package ee.vance.antimatter.mixin.simbe;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.sim.BeDispatch;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** sim.beDispatch: the ticker loop's per block entity chunk check, remembered per chunk. */
@Mixin(Level.class)
public abstract class LevelBeMixin {
    @WrapOperation(method = "tickBlockEntities",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;shouldTickBlocksAt(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean am$shouldTick(Level level, BlockPos pos, Operation<Boolean> original) {
        if (BeDispatch.ready()) {
            int r = BeDispatch.shouldTick(level, pos);
            if (r >= 0) {
                return r == 1;
            }
            boolean v = original.call(level, pos);
            BeDispatch.rememberShouldTick(level, pos, v);
            return v;
        }
        return original.call(level, pos);
    }
}
