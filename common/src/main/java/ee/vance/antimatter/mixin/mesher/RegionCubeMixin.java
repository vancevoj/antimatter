package ee.vance.antimatter.mixin.mesher;

import ee.vance.antimatter.modern.Cube;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** The game's own way to a block, taken once per block while a section is built. */
@Mixin(RenderSectionRegion.class)
abstract class RegionCubeMixin {
    @Shadow @Final private int minSectionX, minSectionY, minSectionZ;
    @Shadow @Final private SectionCopy[] sections;

    /** @author Antimatter
     *  @reason one lookup per block and section */
    @Overwrite
    public BlockState getBlockState(BlockPos pos) {
        Cube c = Cube.current((RenderSectionRegion) (Object) this);
        if (c != null) {
            int i = c.at(pos.getX(), pos.getY(), pos.getZ());
            if (i >= 0) {
                BlockState s = c.states[i];
                return s != null ? s : (c.states[i] = antimatter$game(pos));
            }
        }
        return antimatter$game(pos);
    }

    /** @author Antimatter
     *  @reason one lookup per block and section */
    @Overwrite
    public FluidState getFluidState(BlockPos pos) {
        return getBlockState(pos).getFluidState();
    }

    @Unique
    private BlockState antimatter$game(BlockPos pos) {
        return sections[RenderSectionRegion.index(minSectionX, minSectionY, minSectionZ, pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4)].getBlockState(pos);
    }
}
