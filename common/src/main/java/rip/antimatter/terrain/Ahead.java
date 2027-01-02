package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.ViewFrustum;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockPos;

import java.util.Arrays;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLContext;

/** Give visible rebuilds first choice. Spare work goes in front of the moving
 * view. Reclaim only old invisible meshes, never the block or lighting data. */
final class Ahead {
    private static long[] last=new long[0];
    private static boolean[] asleep=new boolean[0];
    private static int cursor,queued,evicted;
    private static long limit;
    private static int generation;

    private static long budget() {
        long system=Runtime.getRuntime().maxMemory()/6;
        long video=512L<<20;
        if (GLContext.getCapabilities().GL_NVX_gpu_memory_info) {
            int kb=GL11.glGetInteger(0x9048);
            if (kb>0) video=(long)kb*1024/10;
        }
        return Math.max(64L<<20,Math.min(system,video));
    }

    static void update(RenderGlobal renderer,Entity view) {
        if (!Feature.TERRAIN_OLED.on() || !Sections.on()) return;
        ViewFrustum grid=renderer.viewFrustum;
        RenderChunk[] sections=grid.renderChunks;
        long now=System.nanoTime();
        int id=System.identityHashCode(grid);
        if (id!=generation || last.length!=sections.length) {
            generation=id;
            last=new long[sections.length];
            Arrays.fill(last,now);
            asleep=new boolean[last.length];
            limit=budget();
            cursor=0;
        }
        for (RenderGlobal.ContainerLocalRenderInformation entry:renderer.renderInfos) {
            RenderChunk chunk=entry.renderChunk;
            int i=chunk.index;
            if (i<0 || i>=last.length || sections[i]!=chunk) continue;
            last[i]=now;
            if (asleep[i]) {
                asleep[i]=false;
                if (chunk.isNeedsUpdate() && chunk.compiledChunk==CompiledChunk.DUMMY
                        && renderer.renderDispatcher.updateChunkNow(chunk)) chunk.setNeedsUpdate(false);
            }
        }

        boolean shed=Store.usedBytes()>limit;
        int available=shed ? 0 : Math.max(0,4-renderer.chunksToUpdate.size());
        if (!shed && available==0) return;
        double angle=Math.toRadians(view.rotationYaw+Math.max(-36,Math.min(36,(view.rotationYaw-view.prevRotationYaw)*4)));
        double dx=-Math.sin(angle),dz=Math.cos(angle);
        double x=view.posX+6*(view.posX-view.lastTickPosX),z=view.posZ+6*(view.posZ-view.lastTickPosZ);
        RenderChunk best=null;
        double score=Double.POSITIVE_INFINITY;
        long oldest=now-5000000000L;
        for (int j=0;j<Math.min(384,sections.length);j++) {
            if (cursor>=sections.length) cursor=0;
            int i=cursor++;
            RenderChunk c=sections[i];
            if (c==null || i!=c.index || last[i]==now || renderer.chunksToUpdate.contains(c)) continue;
            BlockPos pos=c.getPosition();
            double a=pos.getX()+8-x, b=pos.getY()+8-view.posY, d=pos.getZ()+8-z;
            double distance=a*a+b*b+d*d;
            if (shed) {
                if (last[i]<oldest && distance>16384 && c.compiledChunk!=CompiledChunk.DUMMY && !c.isNeedsUpdate()
                        && !c.compiledChunk.isEmpty()) { best=c; oldest=last[i]; }
            } else if (c.isNeedsUpdate() && distance<65536) {
                double forward=a*dx+d*dz;
                if (forward<0 && distance>4096) continue;
                double priority=distance+.7*b*b-32*forward;
                if (priority<score) { best=c; score=priority; }
            }
        }
        if (best==null) return;
        if (shed) {
            best.stopCompileTask();
            best.setNeedsUpdate(false);
            asleep[best.index]=true;
            evicted++;
        } else if (renderer.chunksToUpdate.add(best)) queued++;
    }
}
