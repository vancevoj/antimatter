package rip.antimatter.sim;

import rip.antimatter.core.Feature;
import net.minecraft.block.state.IBlockState;
import net.minecraft.world.chunk.*;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.network.play.server.S21PacketChunkData;
import java.nio.ByteBuffer;

/** A partial chunk contains both blocks and light. Keep the ordinary full mark if any block changed. */
public final class LightRows {
    private final int mask;
    private final int[] offsets=new int[16];
    private final IBlockState[] blocks;
    private final byte[] emitted,sky;
    private final Chunk owner;

    public static LightRows before(Chunk chunk,S21PacketChunkData packet) {
        if (!Feature.LIGHT_REMESH.on() || packet.func_149274_i()
                || !chunk.getTileEntityMap().isEmpty() || chunk.getClass()!=Chunk.class) return null;
        return new LightRows(chunk,packet.getExtractedSize()&65535);
    }

    private LightRows(Chunk chunk,int mask) {
        owner=chunk;
        this.mask=mask;
        int n=Integer.bitCount(mask);
        blocks=new IBlockState[n*4096]; emitted=new byte[n*2048]; sky=new byte[n*2048];
        int start=0;
        for (int i=0;i<16;i++) if ((mask&(1<<i))!=0) {
            ExtendedBlockStorage s=chunk.getBlockStorageArray()[i];
            offsets[i]=start;
            if (s!=null) {
                for (int j=0;j<4096;j++) blocks[start*2+j]=s.get(j&15,j>>8,(j>>4)&15);
                System.arraycopy(s.getBlocklightArray().getData(),0,emitted,start,2048);
                if (s.getSkylightArray()!=null) System.arraycopy(s.getSkylightArray().getData(),0,sky,start,2048);
            }
            start+=2048;
        }
    }

    public boolean mark(WorldClient world,int x,int z) {
        if (owner!=world.getChunkFromChunkCoords(x>>4,z>>4)) return false;
        for (int i=0;i<16;i++) if ((mask&(1<<i))!=0) {
            ExtendedBlockStorage s=owner.getBlockStorageArray()[i];
            if (s==null) return false;
            for (int j=0;j<4096;j++) if (blocks[2*offsets[i]+j]!=s.get(j&15,j>>8,(j>>4)&15)) return false;
        }
        ByteBuffer oldBlock=ByteBuffer.wrap(emitted),oldSky=ByteBuffer.wrap(sky);
        for (int i=0;i<16;i++) if ((mask&(1<<i))!=0) {
            ExtendedBlockStorage s=owner.getBlockStorageArray()[i];
            ByteBuffer light=ByteBuffer.wrap(s.getBlocklightArray().getData());
            ByteBuffer sun=s.getSkylightArray()==null?null:ByteBuffer.wrap(s.getSkylightArray().getData());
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
