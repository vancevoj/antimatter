package ee.vance.antimatter.mixin.simspread;

import com.google.common.collect.Maps;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.sim.FluidSpread;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

/** sim.fluidSpread, see {@link FluidSpread}. */
@Mixin(FlowingFluid.class)
abstract class FlowingFluidMixin {
    @Shadow
    public abstract FluidState getFlowing(int level, boolean falling);

    @WrapMethod(method = "getSpread")
    private Map<Direction, FluidState> antimatter$enclosed(Level level, BlockPos pos, BlockState state, Operation<Map<Direction, FluidState>> original) {
        return FluidSpread.ready() && FluidSpread.enclosed((FlowingFluid) (Object) this, level, pos) ? Maps.newEnumMap(Direction.class) : original.call(level, pos, state);
    }

    @WrapOperation(method = "getSpread", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FlowingFluid;getNewLiquid(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/material/FluidState;"))
    private FluidState antimatter$side(FlowingFluid self, Level level, BlockPos side, BlockState there, Operation<FluidState> original) {
        return FluidSpread.ready() && FluidSpread.closed(self, level, side, there) ? Fluids.EMPTY.defaultFluidState() : original.call(self, level, side, there);
    }

    @WrapOperation(method = "spread", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FlowingFluid;getNewLiquid(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/material/FluidState;"))
    private FluidState antimatter$below(FlowingFluid self, Level level, BlockPos below, BlockState there, Operation<FluidState> original) {
        if (!FluidSpread.ready() || !FluidSpread.onItself(self, level, below, there)) return original.call(self, level, below, there);
        return getFlowing(8, true);
    }
}
