package rip.antimatter.visual;

import rip.antimatter.core.Feature;
import rip.antimatter.bench.Edition;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;

/** Conservative first-person enclosure test. Any opening to the limit, missing
 * block, unusual camera or unsupported world leaves all rendering intact. */
public final class Room {
    private static final int[] steps={-1,1,-32,32,-1024,1024};
    private static final int[] marks=new int[32768],queue=new int[4096];
    private static int serial;
    private static int minX,minY,minZ,maxX,maxY,maxZ;
    private static int lastX,lastY,lastZ,age;
    private static final BlockPos.MutableBlockPos pos=new BlockPos.MutableBlockPos();
    private static boolean last,hidden;
    private static int worldId;
    private static volatile boolean dirty=true;
    private static long skipped;

    public static void reset() { dirty=true; hidden=false; }

    public static void begin(float partial) {
        hidden=false;
        Minecraft mc=Minecraft.getMinecraft();
        Entity eye=mc.getRenderViewEntity();
        if (eye==null || mc.theWorld==null || !Feature.OLED_SKY.on() || !Edition.standard()
                || mc.gameSettings.thirdPersonView!=0 || eye!=mc.thePlayer || mc.thePlayer.isSpectator()
                || mc.thePlayer.isPlayerSleeping() || mc.thePlayer.isRiding()) return;
        int x=(int)Math.floor(eye.lastTickPosX+(eye.posX-eye.lastTickPosX)*partial);
        int y=(int)Math.floor(eye.lastTickPosY+(eye.posY-eye.lastTickPosY)*partial+eye.getEyeHeight());
        int z=(int)Math.floor(eye.lastTickPosZ+(eye.posZ-eye.lastTickPosZ)*partial);
        if (y<2 || y>253) return;
        int id=System.identityHashCode(mc.theWorld);
        if (dirty || x!=lastX || y!=lastY || z!=lastZ || worldId!=id || ++age>=32) {
            dirty=false;
            worldId=id; lastX=x; lastY=y; lastZ=z; age=0;
            last=closed(mc.theWorld,x,y,z);
        }
        hidden=last && !dirty;
        if (hidden) skipped++;
    }

    private static boolean closed(World world,int x,int y,int z) {
        pos.set(x,y,z);
        if (!world.isBlockLoaded(pos) || world.canSeeSky(pos) || world.getBlockState(pos).getBlock().isOpaqueCube()) return false;
        int key=++serial;
        if (key==0) { java.util.Arrays.fill(marks,0); key=++serial; }
        int start=16+16*32+16*1024;
        queue[0]=start; marks[start]=key;
        int size=1;
        minX=maxX=x; minY=maxY=y; minZ=maxZ=z;
        for (int next=0;next<size;next++) {
            int here=queue[next];
            for (int step:steps) {
                int i=here+step;
                if (marks[i]==key) continue;
                marks[i]=key;
                int dx=(i&31)-16, dy=(i>>10)-16, dz=((i>>5)&31)-16;
                if (Math.abs(dx)>13 || Math.abs(dy)>13 || Math.abs(dz)>13 || dy+y<0 || dy+y>255) return false;
                int a=x+dx,b=y+dy,c=z+dz;
                pos.set(a,b,c);
                if (!world.isBlockLoaded(pos)) return false;
                net.minecraft.block.state.IBlockState state=world.getBlockState(pos);
                if (state.getBlock().isOpaqueCube() && state.getBlock().isFullCube()) continue;
                if (size>=queue.length) return false;
                minX=Math.min(a,minX);minY=Math.min(b,minY);minZ=Math.min(c,minZ);
                maxX=Math.max(a,maxX);maxY=Math.max(b,maxY);maxZ=Math.max(c,maxZ);
                queue[size++]=i;
            }
        }
        return true;
    }
    public static boolean hidden() { return hidden && !dirty; }
    public static boolean outside(double x,double y,double z,double reach) {
        return hidden() && (x+reach<minX || x-reach>maxX+1 || y+reach<minY || y-reach>maxY+1 || z+reach<minZ || z-reach>maxZ+1);
    }
}
