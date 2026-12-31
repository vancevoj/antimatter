package ee.vance.antimatter.mixin.regioncopy;

import ee.vance.antimatter.chunks.RegionCopies;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** chunks.regionCopies: a section keeps the last snapshot a mesh build took of it (see {@link RegionCopies}). */
@Mixin(PalettedContainer.class)
public abstract class PalettedContainerCopyMixin implements RegionCopies.Holder {
    @Unique
    private PalettedContainer<BlockState> antimatter$regionCopy;

    @Override
    public PalettedContainer<BlockState> antimatter$regionCopy() {
        return this.antimatter$regionCopy;
    }

    @Override
    public void antimatter$regionCopy(PalettedContainer<BlockState> copy) {
        this.antimatter$regionCopy = copy;
    }
}
