package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.chunk.*;
import net.minecraft.util.BlockPos;

@Mixin(World.class)
abstract class LastChunk {
    @Unique private Chunk am$last;
    @Unique private Object am$provider;
    @Shadow protected IChunkProvider chunkProvider;
    @Inject(method="getChunkFromBlockCoords(Lnet/minecraft/util/BlockPos;)Lnet/minecraft/world/chunk/Chunk;",at=@At("HEAD"),cancellable=true)
    private void am$last(BlockPos pos,CallbackInfoReturnable<Chunk> ci) {
        if (!Feature.SIM_CHUNK_ACCESS.on()) return;
        Chunk c=am$last;
        if (c!=null && am$provider==chunkProvider && c.isLoaded() && c.xPosition==pos.getX()>>4 && c.zPosition==pos.getZ()>>4) {
            if (!((World)(Object)this).isRemote || chunkProvider.provideChunk(c.xPosition,c.zPosition)==c) ci.setReturnValue(c);
        }
    }
    @Inject(method="getChunkFromBlockCoords(Lnet/minecraft/util/BlockPos;)Lnet/minecraft/world/chunk/Chunk;",at=@At("RETURN"))
    private void am$remember(BlockPos pos,CallbackInfoReturnable<Chunk> ci) {
        if (Feature.SIM_CHUNK_ACCESS.on()) { am$last=ci.getReturnValue(); am$provider=chunkProvider; }
    }
}
