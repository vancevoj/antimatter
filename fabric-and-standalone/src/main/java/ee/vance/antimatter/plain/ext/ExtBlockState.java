package ee.vance.antimatter.plain.ext;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtBlockState {
    private BlockState self() { return (BlockState) this; }
    default int getLightEmission(BlockGetter level, BlockPos pos) { return self().getLightEmission(); }
    default boolean antimatter$supportsExternalFaceHiding() { return false; }
    default boolean antimatter$hidesNeighborFace(BlockGetter level, BlockPos pos, BlockState neighbor, Direction dir) { return false; }
    default boolean antimatter$shouldDisplayFluidOverlay(BlockAndTintGetter level, BlockPos pos, FluidState fluid) {
        Block b = self().getBlock();
        return b instanceof HalfTransparentBlock || b instanceof LeavesBlock;
    }
    default boolean antimatter$shouldHideAdjacentFluidFace(Direction side, FluidState neighbor) { return self().getFluidState().getType().isSame(neighbor.getType()); }
}
