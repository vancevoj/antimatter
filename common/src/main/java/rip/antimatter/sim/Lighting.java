package rip.antimatter.sim;

import rip.antimatter.core.Feature;
import java.util.*;
import net.minecraft.util.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.chunk.Chunk;

/** A light run keeps Minecraft's update queue, ordering, callbacks and light writes.
 * Only the repeated chunk lookups and the final list of sections to draw change. */
public final class Lighting {
    private static final ThreadLocal<Lighting> local=ThreadLocal.withInitial(Lighting::new);
    private final Chunk[] chunks=new Chunk[16];
    private final Map<BlockPos,Integer> before=new HashMap<>();
    private World world;
    private EnumSkyBlock kind;
    private int depth;
    private boolean remesh;
    private BlockPos writing;

    public static void begin(World world,EnumSkyBlock kind) {
        Lighting l=local.get();
        if (++l.depth!=1) return;
        if (!(kind==EnumSkyBlock.SKY ? Feature.LIGHT_ENGINE_SKY.on() : Feature.LIGHT_ENGINE_BLOCK.on())) return;
        l.world=world; l.kind=kind;
        l.remesh=world.isRemote && Feature.LIGHT_ENGINE_REMESH.on();
    }

    public static int get(World world,EnumSkyBlock kind,BlockPos pos) {
        Lighting l=local.get();
        if (world!=l.world || l.depth!=1 || l.kind!=kind || pos.getY()<0 || pos.getY()>=256
                || pos.getX() < -30000000 || pos.getX() >= 30000000 || pos.getZ() < -30000000 || pos.getZ() >= 30000000)
            return world.getLightFor(kind,pos);
        int x=pos.getX()>>4,z=pos.getZ()>>4,i=(x&3)|((z&3)<<2);
        Chunk c=l.chunks[i];
        if (c==null || c.xPosition!=x || c.zPosition!=z || !c.isLoaded()) {
            if (!world.isBlockLoaded(pos)) return world.getLightFor(kind,pos);
            c=world.getChunkFromBlockCoords(pos);
            if (c==null || c.getClass()!=Chunk.class) return world.getLightFor(kind,pos);
            l.chunks[i]=c;
        }
        return c.getLightFor(kind,pos);
    }

    public static void set(World world,EnumSkyBlock kind,BlockPos pos,int value) {
        Lighting l=local.get();
        if (!l.remesh || l.world!=world || l.depth!=1) { world.setLightFor(kind,pos,value); return; }
        if (!l.before.containsKey(pos)) l.before.put(new BlockPos(pos),get(world,kind,pos));
        l.writing=pos;
        try { world.setLightFor(kind,pos,value); }
        finally { l.writing=null; }
    }

    public static boolean defer(BlockPos pos) {
        if (!Feature.LIGHT_ENGINE_REMESH.on()) return false;
        Lighting l=local.get();
        return l.depth==1 && l.remesh && l.writing!=null && pos.equals(l.writing);
    }

    public static void end() {
        Lighting l=local.get();
        if (--l.depth!=0 || l.world==null) return;
        World world=l.world;
        l.world=null; l.remesh=false;
        Arrays.fill(l.chunks,null);
        if (l.before.isEmpty()) return;
        try {
            net.minecraft.client.Minecraft mc=net.minecraft.client.Minecraft.getMinecraft();
            if (mc.theWorld==world && mc.renderGlobal!=null) {
                for (Map.Entry<BlockPos,Integer> entry:l.before.entrySet())
                    if (world.getLightFor(l.kind,entry.getKey())!=entry.getValue()) mc.renderGlobal.notifyLightSet(entry.getKey());
            }
        } finally { l.before.clear(); }
    }
}
