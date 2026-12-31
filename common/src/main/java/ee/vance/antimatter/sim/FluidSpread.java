package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.LavaFluid;
import net.minecraft.world.level.material.WaterFluid;

import java.util.Set;

/**
 * Water and lava that have nowhere to go ({@code sim.fluidSpread}, T0).
 *
 * <p>When a fluid block ticks, vanilla works out for each of the four blocks beside it and for the one below what would stand there if it flowed there, and
 * only then looks whether it can flow there at all. In a lake or a sea it never can: a block that already is a source of the same fluid takes none. All of
 * that work, with its maps, pairs, positions and keys, is thrown away, and Java's collector stops the game to clear it. Here the last question is asked
 * first; where the answer is no, the rest is left out.
 *
 * <p>What a neighbour would become only counts for blocks the fluid can flow into, so every result is the one vanilla has. Off when another mod changes how
 * fluids spread.
 */
public final class FluidSpread {
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private static volatile int state;

    private FluidSpread() {
    }

    public static boolean ready() {
        int s = state;
        if (s == 0) s = check();
        return s > 0 && Feature.SIM_FLUID_SPREAD.on();
    }

    private static synchronized int check() {
        if (state != 0) return state;
        int s = -1;
        try {
            String who = ForeignMixins.touching("net.minecraft.world.level.material.FlowingFluid",
                    Set.of("getSpread", "getNewLiquid", "spread", "spreadToSides", "canPassThrough", "canPassThroughWall", "canSpreadTo", "isSourceBlockOfThisType", "isWaterHole", "canHoldFluid"));
            if (who == null) s = 1;
            else Log.info("sim.fluidSpread: off, " + who + " changes how fluids spread");
        } catch (Throwable t) {
            Log.warn("sim.fluidSpread: off, " + t);
        }
        return state = s;
    }

    private static boolean source(FlowingFluid fluid, FluidState there) {
        return there.getType().isSame(fluid) && there.isSource();
    }

    /** Sources of the same fluid on all four sides: it flows to none of them. */
    public static boolean enclosed(FlowingFluid fluid, Level level, BlockPos pos) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (Direction d : SIDES) if (!source(fluid, level.getBlockState(p.setWithOffset(pos, d)).getFluidState())) return false;
        return true;
    }

    /** The block on one side takes nothing: it is a source already, or a full block. What it would become does not matter then. */
    public static boolean closed(FlowingFluid fluid, Level level, BlockPos side, BlockState there) {
        return source(fluid, there.getFluidState()) || !there.getBlock().hasDynamicShape() && there.isCollisionShapeFullBlock(level, side);
    }

    /** The same fluid below, which nothing of this fluid replaces: only that something of it would stand there counts, and with this fluid above it does. */
    public static boolean onItself(FlowingFluid fluid, Level level, BlockPos below, BlockState there) {
        if (!(fluid instanceof WaterFluid || fluid instanceof LavaFluid) || !(there.getBlock() instanceof LiquidBlock)) return false;
        FluidState f = there.getFluidState();
        if (!f.getType().isSame(fluid) || f.canBeReplacedWith(level, below, fluid.getFlowing(), Direction.DOWN) || f.canBeReplacedWith(level, below, fluid.getSource(), Direction.DOWN)) return false;
        BlockState above = level.getBlockState(below.above());
        return above.getBlock() instanceof LiquidBlock && above.getFluidState().getType().isSame(fluid);
    }
}
