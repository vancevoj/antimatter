package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.chunk.BlockStateContainer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.chunk.IBlockStatePalette;
import net.minecraft.util.BitArray;
import net.minecraft.block.state.IBlockState;

@Mixin(BlockStateContainer.class)
abstract class Palette {
    @Shadow protected BitArray storage;
    @Shadow protected IBlockStatePalette palette;
    @Shadow private int bits;
    @Inject(method="get(I)Lnet/minecraft/block/state/IBlockState;",at=@At("HEAD"),cancellable=true)
    private void am$fast(int index,CallbackInfoReturnable<IBlockState> ci) {
        if (!Feature.PALETTE_READS.on() || index<0 || index>=4096) return;
        int width=bits;
        if (width<1 || width>16) return;
        long[] words=storage.getBackingLongArray();
        int bit=index*width;
        int word=bit>>>6;
        long raw=words[word]>>>(bit&63);
        if ((bit&63)+width>64) raw|=words[word+1]<<(-bit&63);
        IBlockState value=palette.getBlockState((int)raw & ((1<<width)-1));
        if (value!=null) ci.setReturnValue(value);
    }
}
