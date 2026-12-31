package ee.vance.antimatter.mixin.mesher;

import ee.vance.antimatter.mesher.InfoHolder;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** One field per block state for the mesher's cached facts. No behaviour change. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateInfoMixin implements InfoHolder {
    /** Plain field: StateInfo is immutable with final fields, so a racy read sees it whole or not at all. */
    @Unique
    private Object antimatter$info;

    @Override
    public Object antimatter$meshInfo() {
        return antimatter$info;
    }

    @Override
    public void antimatter$meshInfo(Object info) {
        antimatter$info = info;
    }
}
