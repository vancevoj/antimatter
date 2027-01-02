package rip.antimatter.sim;

import rip.antimatter.core.Feature;
import net.minecraft.world.chunk.*;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.network.play.server.S21PacketChunkData;
import java.nio.ByteBuffer;

/** A partial chunk contains both blocks and light. Keep the ordinary full mark if any block changed. */
public final class LightRows {
    private final int mask;
    private final int[] offsets=new int[16];
    private final byte[] ids, upper, data;
    private final byte[] emitted,sky;
    private final Chunk owner;

    public static LightRows before(Chunk chunk,S21PacketChunkData packet) {
        if (!Feature.LIGHT_REMESH.on() || packet.func_149274_i()
                || !chunk.chunkTileEntityMap.isEmpty() || chunk.getClass()!=Chunk.class) return null;
        return new LightRows(chunk,packet.func_149276_g()&65535);
    }

    private LightRows(Chunk chunk,int mask) {
        owner=chunk;
        this.mask=mask;
        int n=Integer.bitCount(mask);
        ids=new byte[n*4096]; upper=new byte[n*2048]; data=new byte[n*2048]; emitted=new byte[n*2048]; sky=new byte[n*2048];
        int start=0;
        for (int i=0;i<16;i++) if ((mask&(1<<i))!=0) {
            ExtendedBlockStorage s=chunk.getBlockStorageArray()[i];
            offsets[i]=start;
            if (s!=null) {
                System.arraycopy(s.getBlockLSBArray(),0,ids,start*2,4096);
                System.arraycopy(s.getMetadataArray().data,0,data,start,2048);
                if (s.getBlockMSBArray()!=null) System.arraycopy(s.getBlockMSBArray().data,0,upper,start,2048);
                System.arraycopy(s.getBlocklightArray().data,0,emitted,start,2048);
                if (s.getSkylightArray()!=null) System.arraycopy(s.getSkylightArray().data,0,sky,start,2048);
            }
            start+=2048;
        }
    }

    public boolean mark(WorldClient world,int x,int z) {
        if (owner!=world.getChunkFromChunkCoords(x>>4,z>>4)) return false;
        for (int i=0;i<16;i++) if ((mask&(1<<i))!=0) {
            ExtendedBlockStorage s=owner.getBlockStorageArray()[i];
            if (s==null) return false;
            byte[] hi = s.getBlockMSBArray() == null ? null : s.getBlockMSBArray().data;
            byte[] low = s.getBlockLSBArray(), meta = s.getMetadataArray().data;
            for (int j=0;j<4096;j++) if (ids[2*offsets[i]+j]!=low[j]) return false;
            for (int j=0;j<2048;j++) {
                if (data[offsets[i]+j] != meta[j] || upper[offsets[i]+j] != (hi==null ? 0 : hi[j])) return false;
            }
        }
        ByteBuffer oldBlock=ByteBuffer.wrap(emitted),oldSky=ByteBuffer.wrap(sky);
        for (int i=0;i<16;i++) if ((mask&(1<<i))!=0) {
            ExtendedBlockStorage s=owner.getBlockStorageArray()[i];
            ByteBuffer light=ByteBuffer.wrap(s.getBlocklightArray().data);
            ByteBuffer sun=s.getSkylightArray()==null?null:ByteBuffer.wrap(s.getSkylightArray().data);
            for (int j=0;j<2048;j+=8) {
                int p=offsets[i]+j;
                if (Feature.LIGHT_ROW_DIFF.on() && light.getLong(j)==oldBlock.getLong(p)
                        && (sun==null || sun.getLong(j)==oldSky.getLong(p))) continue;
                int y=i*16+(j>>7),slice=z+((j>>3)&15);
                int lo=16,hi=-1;
                for (int k=0;k<8;k++) {
                    int change=(light.get(j+k)^emitted[p+k]) | (sun==null?0:sun.get(j+k)^sky[p+k]);
                    if (change==0) continue;
                    lo=Math.min(lo,k*2+((change&15)==0?1:0));
                    hi=k*2+((change&240)==0?0:1);
                }
                if (hi>=0) world.markBlockRangeForRenderUpdate(x+lo,y,slice,x+hi,y,slice);
            }
        }
        return true;
    }
}
