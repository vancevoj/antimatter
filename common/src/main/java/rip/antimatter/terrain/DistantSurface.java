package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.gl.GL;
import rip.antimatter.frame.FrameTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumWorldBlockLayer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import java.nio.*;
import java.util.List;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30.*;

/** Hold full resolution colour and depth only when every visible terrain layer is distant.
 * Never splice at a distance boundary. A changed mesh, camera, target or world tick expires both copies. */
final class DistantSurface {
    private static final class Copy {
        int fbo,color,depth;
        void free() {
            if (fbo!=0) {
                glDeleteFramebuffers(fbo);
                glDeleteRenderbuffers(color);
                glDeleteRenderbuffers(depth);
                fbo=0;
            }
        }
        void create() {
            int bound=glGetInteger(GL_RENDERBUFFER_BINDING);
            fbo=glGenFramebuffers();
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fbo);
            color=attach(GL_RGBA8,GL_COLOR_ATTACHMENT0);
            depth=attach(stencil ? GL_DEPTH24_STENCIL8 : GL14.GL_DEPTH_COMPONENT24,
                    stencil ? GL_DEPTH_STENCIL_ATTACHMENT : GL_DEPTH_ATTACHMENT);
            glBindRenderbuffer(GL_RENDERBUFFER,bound);
            if (glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("Unsupported surface");
        }
        int attach(int format,int attachment) {
            int id=glGenRenderbuffers();
            glBindRenderbuffer(GL_RENDERBUFFER,id);
            glRenderbufferStorage(GL_RENDERBUFFER,format,w,h);
            glFramebufferRenderbuffer(GL_DRAW_FRAMEBUFFER,attachment,GL_RENDERBUFFER,id);
            return id;
        }
        boolean copy(boolean save) {
            GL.sync();
            int read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
            int draw=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            if (draw!=target || glIsEnabled(GL_SCISSOR_TEST) || (!save && fbo==0)) return false;
            try {
                if (fbo==0) create();
                glBindFramebuffer(GL_READ_FRAMEBUFFER,save?target:fbo);
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,save?fbo:target);
                glBlitFramebuffer(0,0,w,h,0,0,w,h,GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT,GL_NEAREST);
                return true;
            } finally {
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,draw);
                glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
            }
        }
    }
    private static final Copy opaque=new Copy(),water=new Copy();
    private static final IntBuffer view=BufferUtils.createIntBuffer(16);
    private static final FloatBuffer matrix=BufferUtils.createFloatBuffer(16);
    private static final float[] sample=new float[32],stored=new float[32];
    private static long tick,time,frame,activity,uses,saves;
    private static boolean valid,save,reuse,combined,stencil;
    private static int w,h,target,version,world;
    private static double sx,sy,sz;

    private static boolean same(double x,double y,double z) {
        double dx=x-sx,dy=y-sy,dz=z-sz;
        boolean longer=Feature.LONGER_REUSE.on();
        if (dx*dx+dy*dy+dz*dz>(longer?.0004:.000016)) return false;
        for (int i=0;i<32;i++) if (Math.abs(sample[i]-stored[i])>(longer?.00008f:.00002f)) return false;
        return true;
    }

    static boolean before(Minecraft mc,EnumWorldBlockLayer layer,List<Store.Piece>[] pieces,double x,double y,double z) {
        if (!Feature.TERRAIN_SURFACE.on()) {
            if (opaque.fbo!=0) { opaque.free(); water.free(); }
            valid=save=reuse=false;
            return false;
        }
        if (layer==EnumWorldBlockLayer.TRANSLUCENT) {
            if (frame!=FrameTimeline.frameIndex() || activity!=GL.activity() || mc.gameSettings.clouds!=0
                    || mc.theWorld.isRaining() || version!=Store.version || pieces[layer.ordinal()].isEmpty()) {
                save=false;
                return false;
            }
            if (reuse && combined) return water.copy(false);
            return false;
        }
        if (layer!=EnumWorldBlockLayer.SOLID) return reuse && frame==FrameTimeline.frameIndex();
        frame=FrameTimeline.frameIndex();
        save=reuse=false;
        if (!GLContext.getCapabilities().OpenGL30 || mc.gameSettings.anaglyph
                || !rip.antimatter.bench.Edition.standard() || rip.antimatter.land.Land.visible()
                || rip.antimatter.shading.Shaders.active() || pieces[0].isEmpty()
                || !Store.distant(pieces,x,y,z)) { valid=false; return false; }
        GL.sync();
        int fb=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        if (fb==0 || glGetInteger(GL_DEPTH_BITS)!=24 || glGetInteger(GL13.GL_SAMPLES)!=0
                || glGetInteger(GL20.GL_CURRENT_PROGRAM)!=0) { valid=false; return false; }
        GL.glGetInteger(GL_VIEWPORT,view);
        if (view.get(0)!=0 || view.get(1)!=0 || view.get(2)<=0 || view.get(3)<=0
                || (long)view.get(2)*view.get(3)>9000000L) { valid=false; return false; }
        boolean packed=glGetInteger(GL_STENCIL_BITS)>0;
        if (w!=view.get(2) || h!=view.get(3) || packed!=stencil) {
            opaque.free(); water.free(); valid=false;
            w=view.get(2); h=view.get(3); stencil=packed;
        }
        GL.model(sample);
        GL.glGetFloat(GL_PROJECTION_MATRIX,matrix);
        for (int i=0;i<16;i++) sample[16+i]=matrix.get(i);
        long now=System.nanoTime(), current=mc.theWorld.getTotalWorldTime();
        int id=System.identityHashCode(mc.theWorld);
        if (valid && world==id && version==Store.version && target==fb && tick==current && now-time<(Feature.LONGER_REUSE.on()?49000000L:32000000L)
                && same(x,y,z) && opaque.copy(false)) {
            uses++;
            reuse=true;
            return true;
        }
        target=fb; tick=current; version=Store.version; time=now; world=id;
        System.arraycopy(sample,0,stored,0,32);
        sx=x; sy=y; sz=z;
        valid=combined=false;
        save=true;
        return false;
    }

    static void after(EnumWorldBlockLayer layer) {
        if (!save && !reuse) return;
        try {
            if (layer==EnumWorldBlockLayer.CUTOUT) {
                if (save) {
                    valid=opaque.copy(true);
                    if (valid) saves++;
                }
                activity=GL.activity();
            } else if (layer==EnumWorldBlockLayer.TRANSLUCENT && save && valid) {
                combined=water.copy(true);
            }
        } catch (RuntimeException unsupported) {
            valid=save=reuse=false;
            Guard.off(Feature.TERRAIN_SURFACE,"No compatible colour and depth target");
        }
    }
}
