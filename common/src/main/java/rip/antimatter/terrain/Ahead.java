package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.entity.EntityLivingBase;
import rip.antimatter.mesher.Detail;
import net.minecraft.client.Minecraft;
import java.util.List;

import java.util.Arrays;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLContext;

/** Give visible rebuilds first choice. Spare work goes in front of the moving
 * view. Reclaim only old invisible meshes, never the block or lighting data. */
public final class Ahead {
    private static long[] last=new long[0];
    private static boolean[] asleep=new boolean[0];
    private static int cursor,queued,evicted;
    private static long limit;
    private static int sleeping;

    private static long budget() {
        long system=Runtime.getRuntime().maxMemory()/6;
        long video=512L<<20;
        if (GLContext.getCapabilities().GL_NVX_gpu_memory_info) {
            int kb=GL11.glGetInteger(0x9048);
            if (kb>0) video=(long)kb*1024/10;
        }
        return Math.max(64L<<20,Math.min(system,video));
    }

    static void reset(int count) {
        last=new long[count];
        asleep=new boolean[count];
        cursor=0;
        limit=0;
        sleeping=0;
        Detail.reset(count);
    }

    public static void update(WorldRenderer[] sections,List<WorldRenderer> dirty) {
        if (!Land.enabled() || sections==null || last.length!=sections.length || sections.length==0) return;
        Minecraft mc=Minecraft.getMinecraft();
        EntityLivingBase view=mc.renderViewEntity;
        if (view==null) return;
        Detail.update(mc);
        boolean ahead=Feature.TERRAIN_OLED.on();
        long now=System.nanoTime();
        if (ahead && limit==0) {
            limit=budget();
            Arrays.fill(last,now);
        }
        // Wake an evicted section before it can enter the draw list.
        if (ahead || sleeping>0) for (int i=0;i<sections.length;i++) {
            WorldRenderer w=sections[i];
            if (w==null || !w.isInFrustum) continue;
            last[i]=now;
            if (!asleep[i]) continue;
            asleep[i]=false;
            sleeping--;
            if (!w.needsUpdate) {
                w.markDirty();
                try { Land.waking=true; w.updateRenderer(view); }
                finally { Land.waking=false; }
            }
        }
        boolean shed=ahead && Store.usedBytes()>limit;
        double angle=Math.toRadians(view.rotationYaw+Math.max(-36,Math.min(36,(view.rotationYaw-view.prevRotationYaw)*4)));
        double dx=-Math.sin(angle),dz=Math.cos(angle);
        double x=view.posX+6*(view.posX-view.lastTickPosX),z=view.posZ+6*(view.posZ-view.lastTickPosZ);
        int best=-1,changed=0;
        double score=Double.POSITIVE_INFINITY;
        long oldest=now-5000000000L;
        for (int j=0;j<Math.min(384,sections.length);j++) {
            if (cursor>=sections.length) cursor=0;
            int i=cursor++;
            WorldRenderer c=sections[i];
            if (c==null || asleep[i]) continue;
            if (changed<4 && !c.needsUpdate && Detail.differs(c,view.posX,view.posZ)) {
                c.markDirty();
                dirty.add(c);
                changed++;
            }
            if (!ahead || c.isInFrustum) continue;
            double a=c.posX+8-x, b=c.posY+8-view.posY, d=c.posZ+8-z;
            double distance=a*a+b*b+d*d;
            if (shed) {
                if (last[i]<oldest && distance>16384 && !c.needsUpdate && Land.buffered(c.chunkIndex)) {
                    best=i;
                    oldest=last[i];
                }
            } else if (c.needsUpdate && distance<65536 && rip.antimatter.mesher.Builds.outstanding()<4) {
                double forward=a*dx+d*dz;
                if (forward<0 && distance>4096) continue;
                double priority=distance+.7*b*b-32*forward;
                if (priority<score) { best=i; score=priority; }
            }
        }
        if (best<0) return;
        WorldRenderer w=sections[best];
        if (shed) {
            Land.evict(w.chunkIndex);
            asleep[best]=true;
            sleeping++;
            evicted++;
        } else if (dirty.size()<=4 && dirty.remove(w)) {
            w.updateRenderer(view);
            queued++;
        }
    }
}
