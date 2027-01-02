package rip.antimatter.sim;

import rip.antimatter.core.Feature;
import java.util.*;
import net.minecraft.world.*;
import net.minecraft.world.chunk.Chunk;

/** A light run keeps Minecraft's update queue, ordering, callbacks and light writes.
 * Only the repeated chunk lookups and the final list of sections to draw change. */
public final class Lighting {
    private static final ThreadLocal<Lighting> local=ThreadLocal.withInitial(Lighting::new);
    private final Chunk[] chunks=new Chunk[16];
    private final Map<Long,Integer> before=new HashMap<>();
    private World world;
    private EnumSkyBlock kind;
    private int depth;
    private boolean remesh;
    private long writing = -1;

    public static void begin(World world,EnumSkyBlock kind) {
        Lighting l=local.get();
        if (++l.depth!=1) return;
        if (!(kind==EnumSkyBlock.Sky ? Feature.LIGHT_ENGINE_SKY.on() : Feature.LIGHT_ENGINE_BLOCK.on())) return;
        l.world=world; l.kind=kind;
        l.remesh=world.isRemote && Feature.LIGHT_ENGINE_REMESH.on();
    }

    public static int get(World world, EnumSkyBlock kind, int x, int y, int z) {
        Lighting l = local.get();
        if (world != l.world || l.depth != 1 || l.kind != kind || y < 0 || y >= 256
                || x < -30000000 || x >= 30000000 || z < -30000000 || z >= 30000000)
            return world.getSavedLightValue(kind, x, y, z);
        int cx = x >> 4, cz = z >> 4, i = (cx & 3) | ((cz & 3) << 2);
        Chunk c = l.chunks[i];
        if (c == null || c.xPosition != cx || c.zPosition != cz || !c.isChunkLoaded) {
            if (!world.blockExists(x, y, z)) return world.getSavedLightValue(kind, x, y, z);
            c = world.getChunkFromChunkCoords(cx, cz);
            if (c == null || c.getClass() != Chunk.class) return world.getSavedLightValue(kind, x, y, z);
            l.chunks[i] = c;
        }
        return c.getSavedLightValue(kind, x & 15, y, z & 15);
    }

    private static long key(int x, int y, int z) {
        return ((long) x << 38) | ((z & 0x3ffffffL) << 12) | (y & 4095);
    }

    public static void set(World world, EnumSkyBlock kind, int x, int y, int z, int value) {
        Lighting l = local.get();
        if (!l.remesh || l.world != world || l.depth != 1 || y < 0 || y > 255) {
            world.setLightValue(kind, x, y, z, value);
            return;
        }
        long pos = key(x,y,z);
        if (!l.before.containsKey(pos)) l.before.put(pos, get(world, kind, x, y, z));
        l.writing = pos;
        try { world.setLightValue(kind, x, y, z, value); }
        finally { l.writing = -1; }
    }

    public static boolean defer(int x, int y, int z) {
        if (!Feature.LIGHT_ENGINE_REMESH.on()) return false;
        Lighting l = local.get();
        return l.depth == 1 && l.remesh && l.writing != -1 && l.writing == key(x,y,z);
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
                for (Map.Entry<Long, Integer> entry : l.before.entrySet()) {
                    long key = entry.getKey();
                    int x = (int) (key >> 38), z = (int) (key << 26 >> 38), y = (int) (key & 4095);
                    if (world.getSavedLightValue(l.kind, x, y, z) != entry.getValue())
                        mc.renderGlobal.markBlockForRenderUpdate(x,y,z);
                }
            }
        } finally { l.before.clear(); }
    }
}
