package ee.vance.antimatter.mixin.siminside;

import ee.vance.antimatter.sim.RandomPicks;
import ee.vance.antimatter.sim.SectionMask;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.sectionMask: which layers of a section hold blocks that reach out of their cell or react to entities. */
@Mixin(LevelChunkSection.class)
public abstract class SectionMaskMixin implements SectionMask.Holder, RandomPicks.Holder {
    @Unique
    private int am$mask;
    /** The epoch the mask belongs to; 0: not counted, so writes need not look. */
    @Unique
    private int am$counted;

    /** The contents the two sets of bits below belong to; null after any write. */
    @Unique
    private Object am$counts;
    @Unique
    private long am$ticking;
    @Unique
    private long am$solid;

    @Override
    public long am$ticking(PalettedContainer.Data<BlockState> data) {
        if (this.am$counts != data) this.am$count(data);
        return this.am$ticking;
    }

    @Override
    public long am$solid(PalettedContainer.Data<BlockState> data) {
        if (this.am$counts != data) this.am$count(data);
        return this.am$solid;
    }

    @Unique
    private void am$count(PalettedContainer.Data<BlockState> data) {
        this.am$ticking = RandomPicks.count(data.palette());
        this.am$solid = RandomPicks.countSolid(data.palette());
        this.am$counts = data;
    }

    @Override
    public int am$mask() {
        int now = SectionMask.epoch;
        if (this.am$counted != now) {
            this.am$mask = SectionMask.count((LevelChunkSection) (Object) this);
            this.am$counted = now;
        }
        return this.am$mask;
    }

    @ModifyVariable(method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("HEAD"), argsOnly = true)
    private BlockState am$write(BlockState state, int x, int y, int z) {
        if (this.am$counted != 0) this.am$mask |= SectionMask.bits(state) << (y & 15);
        this.am$counts = null;
        return state;
    }

    @Inject(method = {"read", "recalcBlockCounts"}, at = @At("HEAD"))
    private void am$replaced(CallbackInfo ci) {
        this.am$counted = 0;
        this.am$counts = null;
    }
}
