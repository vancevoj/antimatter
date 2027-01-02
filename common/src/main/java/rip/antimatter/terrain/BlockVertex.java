package rip.antimatter.terrain;

import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;

/** Lossless position storage. Promote the entire mesh if even one coordinate needs more precision. */
final class BlockVertex {
    static final int STRIDE=24;
    private static ByteBuffer scratch;
    private BlockVertex() {}

    static ByteBuffer compact(ByteBuffer source,int count) {
        int bytes=count*STRIDE;
        if (scratch==null || scratch.capacity()<bytes) scratch=BufferUtils.createByteBuffer(Math.max(65536,bytes));
        scratch.clear();
        for (int i=0;i<count;i++) {
            int base=i*Store.VERTEX;
            for (int j=0;j<12;j+=4) {
                int position=source.getInt(base+j);
                int power=((position>>>23)&255)-112;
                if ((position&0x7fffffff)==0) power=0;
                else if (power<=0 || power>=31 || (position&8191)!=0) return null;
                scratch.putShort((short)((position>>>16&0x8000) | power<<10 | (position>>>13&1023)));
            }
            scratch.putShort((short)0);
            scratch.putLong(source.getLong(base+12));
            scratch.putLong(source.getLong(base+20));
        }
        scratch.flip();
        return scratch;
    }
}
