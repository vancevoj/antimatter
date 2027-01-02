package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.multiplayer.ChunkProviderClient;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.chunk.Chunk;

@Mixin(ChunkProviderClient.class)
abstract class ClientGrid {
    @Unique private final Chunk[] am$grid = new Chunk[4096];
    @Inject(method="loadChunk",at=@At("RETURN"))
    private void am$loaded(int x,int z,CallbackInfoReturnable<Chunk> ci) {
        am$grid[(x&63)|((z&63)<<6)] = ci.getReturnValue();
    }
    @Inject(method="unloadChunk",at=@At("RETURN"))
    private void am$unloaded(int x,int z,CallbackInfo ci) {
        am$grid[(x&63)|((z&63)<<6)] = null;
    }
    @Inject(method="provideChunk(II)Lnet/minecraft/world/chunk/Chunk;",at=@At("HEAD"),cancellable=true)
    private void am$cached(int x,int z,CallbackInfoReturnable<Chunk> ci) {
        if (!Feature.CLIENT_INDEX.on()) return;
        Chunk c=am$grid[(x&63)|((z&63)<<6)];
        if (c!=null && c.xPosition==x && c.zPosition==z && c.isChunkLoaded) ci.setReturnValue(c);
    }
}
