package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.chunk.BlockStateContainer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.chunk.*;
import net.minecraft.util.BitArray;
import net.minecraft.block.state.IBlockState;

@Mixin(BlockStateContainer.class)
abstract class PackSection {
    @Shadow protected BitArray storage;
    @Shadow protected IBlockStatePalette palette;
    @Shadow private int bits;
    @Unique private static final ThreadLocal<int[]> am$ids=ThreadLocal.withInitial(()->new int[256]);
    @Inject(method="getDataForNBT",at=@At("HEAD"),cancellable=true)
    private void am$write(byte[] ids,NibbleArray low,CallbackInfoReturnable<NibbleArray> ci) {
        if (!Feature.CHUNK_PACK.on() || bits>8 || bits<1 || ids.length!=4096) return;
        int[] indexed=am$ids.get();
        java.util.Arrays.fill(indexed,0,1<<bits,Integer.MIN_VALUE);
        NibbleArray upper=null;
        for (int i=0;i<4096;i++) {
            int value=storage.getAt(i);
            int id=indexed[value];
            if (id==Integer.MIN_VALUE) {
                IBlockState state=palette.getBlockState(value);
                id=Block.BLOCK_STATE_IDS.get(state==null ? Blocks.AIR.getDefaultState() : state);
                indexed[value]=id;
            }
            ids[i]=(byte)(id>>4);
            low.setIndex(i,id&15);
            if ((id&0xf000)!=0) {
                if (upper==null) upper=new NibbleArray();
                upper.setIndex(i,id>>12&15);
            }
        }
        ci.setReturnValue(upper);
    }
}
