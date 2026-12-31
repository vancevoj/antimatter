package ee.vance.antimatter.mixin.simbe;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.sim.BeDispatch;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** sim.beDispatch: the wrapper's chunk check remembered per chunk, its validity check remembered per state. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class BoundTickingMixin {
    /** The last state this block entity's type accepted (isValid depends only on the state's block). */
    @Unique
    private BlockState am$valid;

    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;isTicking(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean am$isTicking(LevelChunk chunk, BlockPos pos, Operation<Boolean> original) {
        if (BeDispatch.ready()) {
            int r = BeDispatch.isTicking(chunk, pos);
            if (r >= 0) {
                return r == 1;
            }
        }
        return original.call(chunk, pos);
    }

    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BlockEntityType;isValid(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean am$isValid(BlockEntityType<?> type, BlockState state, Operation<Boolean> original) {
        if (state == this.am$valid && BeDispatch.ready()) {
            BeDispatch.validHits++;
            return true;
        }
        boolean v = original.call(type, state);
        this.am$valid = v ? state : null;
        return v;
    }
}
