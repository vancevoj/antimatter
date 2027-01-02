package rip.antimatter.mesher;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;

/** The light a block gives to what stands around it: its light level, whatever brightness it draws itself with. */
public final class Given {
    private Given() {
    }

    public static int light(BlockAndTintGetter level, BlockState state, BlockPos pos) {
        return level.getBrightness(LightLayer.SKY, pos) << 20 | Math.max(level.getBrightness(LightLayer.BLOCK, pos), state.getLightEmission(level, pos)) << 4;
    }
}
