package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.network.NetHandlerPlayClient;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.sim.LightRows;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.network.play.server.S21PacketChunkData;
import net.minecraft.world.chunk.Chunk;

@Mixin(NetHandlerPlayClient.class)
abstract class IncomingLight {
    @Unique private LightRows am$old;
    @Inject(method={"handleChunkData","handleMapChunkBulk"},at=@At("RETURN"))
    private void am$applied(CallbackInfo ci) { rip.antimatter.frame.ChunkFlow.chunk(); }

    @Redirect(method="handleChunkData",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/chunk/Chunk;fillChunk([BIIZ)V"))
    private void am$read(Chunk chunk,byte[] input,int mask,int high,boolean full,S21PacketChunkData packet) {
        am$old=LightRows.before(chunk,packet);
        chunk.fillChunk(input,mask,high,full);
    }
    @Redirect(method="handleChunkData",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/multiplayer/WorldClient;markBlockRangeForRenderUpdate(IIIIII)V"),require=0)
    private void am$dirty(WorldClient world,int x,int y,int z,int xx,int yy,int zz) {
        LightRows saved=am$old;
        am$old=null;
        if (saved==null || !saved.mark(world,x,z)) world.markBlockRangeForRenderUpdate(x,y,z,xx,yy,zz);
    }
}
