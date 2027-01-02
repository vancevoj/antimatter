package rip.antimatter.entity;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.Sink;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.Vec3i;
import java.lang.reflect.Method;
import java.util.List;

/** An untinted model face needs no per-vertex colour work if it is already white.
 * Forge supplies its own normals. Different layouts, custom quads and tints stay with the game. */
public final class ItemLists {
    private static int[] data=new int[28*32];
    private static final Method format=forgeFormat();
    private static int grouped;
    private static Method forgeFormat() {
        try { return BakedQuad.class.getMethod("getFormat"); }
        catch (ReflectiveOperationException vanilla) { return null; }
    }
    public static boolean emit(WorldRenderer sink,List<BakedQuad> list,int color) {
        if (color!=-1 || !Feature.ITEM_LISTS.on() || list.isEmpty() || list.size()>1024 || !(sink instanceof Sink)
                || sink.getVertexFormat()!=DefaultVertexFormats.ITEM || DefaultVertexFormats.ITEM.getNextOffset()!=28) return false;
        if (data.length<list.size()*28) data=new int[list.size()*56];
        int offset=0;
        for (int i=0;i<list.size();i++) {
            BakedQuad quad=list.get(i);
            if (quad.getClass()!=BakedQuad.class || quad.hasTintIndex()) return false;
            if (format!=null) {
                try { if (format.invoke(quad)!=DefaultVertexFormats.ITEM) return false; }
                catch (ReflectiveOperationException ex) { return false; }
            }
            int[] src=quad.getVertexData();
            if (src.length!=28 || format!=null && (src[3]&src[10]&src[17]&src[24])!=-1) return false;
            System.arraycopy(src,0,data,offset,28);
            if (format==null) {
                Vec3i n=quad.getFace().getDirectionVec();
                int normal=(127*n.getX()&255) | ((127*n.getY()&255)<<8) | ((127*n.getZ()&255)<<16);
                for (int j=6;j<28;j+=7) {
                    data[offset+j-3]=-1;
                    data[offset+j]=normal;
                }
            }
            offset+=28;
        }
        ((Sink)sink).am$put(data,offset);
        grouped++;
        return true;
    }
}
