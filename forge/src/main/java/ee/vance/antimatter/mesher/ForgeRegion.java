package ee.vance.antimatter.mesher;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

/** What Forge asks a world for on top. */
final class ForgeRegion extends Region {
    @Override public boolean isSideSolid(BlockPos p, EnumFacing side, boolean normally) {
        if (p.getY() < 0 || p.getY() > 255) return normally;
        IBlockState s = getBlockState(p);
        return s.getBlock().isSideSolid(s, this, p, side);
    }

    @Override public boolean isAirBlock(BlockPos p) {
        IBlockState s = getBlockState(p);
        return s.getBlock().isAir(s, this, p);
    }
}
