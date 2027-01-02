package rip.antimatter.land;

import net.minecraftforge.common.util.ForgeDirection;

/** Forge asks for one thing more. */
final class LandSight extends LandModels {
    @Override public boolean isSideSolid(int x, int y, int z, ForgeDirection side, boolean unknown) {
        return (of(at.block(x, y, z)) & FULL) != 0;
    }
}
