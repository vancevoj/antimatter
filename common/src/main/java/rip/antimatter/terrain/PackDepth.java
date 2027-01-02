package rip.antimatter.terrain;

import rip.antimatter.gl.GL;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

import java.nio.ByteBuffer;
import java.util.List;

/** Sample both choices on the actual pack. Timestamp results are polled on
 * subsequent frames, never waited on. Keep vanilla's order of equal-depth faces. */
final class PackDepth {
    private static final ByteBuffer mask=BufferUtils.createByteBuffer(16);
    private static final int[] query=new int[2];
    private static boolean measuring,extra,enabled;
    private static long next;
    private static int samples,passes;
    private static long direct,two;

    private static void sample(long now) {
        if (!measuring) return;
        if (GL15.glGetQueryObjecti(query[1],GL15.GL_QUERY_RESULT_AVAILABLE)==0
                || GL15.glGetQueryObjecti(query[0],GL15.GL_QUERY_RESULT_AVAILABLE)==0) return;
        long elapsed=ARBTimerQuery.glGetQueryObjectui64(query[1],GL15.GL_QUERY_RESULT)
                -ARBTimerQuery.glGetQueryObjectui64(query[0],GL15.GL_QUERY_RESULT);
        measuring=false;
        if (elapsed<1 || elapsed>200000000L) return;
        if (extra) two+=elapsed; else direct+=elapsed;
        if (++samples==8) {
            enabled=two<direct*.96;
            samples=0; direct=two=0;
            next=now+4000000000L;
        }
    }

    static boolean draw(List<Store.Piece> pieces,double x,double y,double z) {
        ContextCapabilities caps=GLContext.getCapabilities();
        if (pieces.isEmpty() || !(caps.OpenGL33 || caps.GL_ARB_timer_query)) return false;
        long now=System.nanoTime();
        sample(now);
        boolean time=!measuring && now>=next;
        boolean depth=time?(samples%4==1 || samples%4==2):enabled;
        if (!time && !depth) return false;
        GL.sync();
        if (GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)==0 || !GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
                || GL11.glGetInteger(GL11.GL_DEPTH_FUNC)!=GL11.GL_LEQUAL || !GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
                || GL11.glIsEnabled(GL11.GL_BLEND) || GL11.glIsEnabled(GL11.GL_STENCIL_TEST)) return false;
        GL11.glGetBoolean(GL11.GL_COLOR_WRITEMASK,mask);
        for (int i=0;i<4;i++) if (mask.get(i)==0) return false;
        if (time) {
            if (query[0]==0) { query[0]=GL15.glGenQueries(); query[1]=GL15.glGenQueries(); }
            ARBTimerQuery.glQueryCounter(query[0],ARBTimerQuery.GL_TIMESTAMP);
        }
        if (depth) {
            try {
                GL.glColorMask(false,false,false,false);
                Store.drawSections(pieces,x,y,z,true);
                GL.glColorMask(true,true,true,true);
                GL.glDepthFunc(GL11.GL_EQUAL);
                GL.glDepthMask(false);
                Store.drawSections(pieces,x,y,z,true);
                passes++;
            } finally {
                GL.glColorMask(true,true,true,true);
                GL.glDepthMask(true);
                GL.glDepthFunc(GL11.GL_LEQUAL);
                GL.sync();
            }
        } else Store.drawSections(pieces,x,y,z,true);
        if (time) {
            ARBTimerQuery.glQueryCounter(query[1],ARBTimerQuery.GL_TIMESTAMP);
            measuring=true; extra=depth;
        }
        return true;
    }
}
