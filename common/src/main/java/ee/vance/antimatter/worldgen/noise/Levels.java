package ee.vance.antimatter.worldgen.noise;

import it.unimi.dsi.fastutil.longs.Long2IntFunction;
import java.util.concurrent.atomic.AtomicLongArray;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

/**
 * The height of the land as the underground water asks for it, remembered for the whole world: thirteen places around every water centre, up to three
 * chunks away, and every centre is asked by up to four chunks. The answer is a pure function of the place as long as none of the chunk's own caches
 * covers it (then the game reads the cache, which can differ in the last bit), and as long as no old land is blended in.
 * One entry is one long: place along x and z in steps of four blocks (24 bits each) and the height (16 bits), so it is always whole.
 */
public final class Levels {
    private static final int SIZE = 1 << 14;
    private static final long NONE = Long.MIN_VALUE;
    private final AtomicLongArray entries = new AtomicLongArray(SIZE);

    Levels() {
        for (int i = 0; i < SIZE; i++) this.entries.setPlain(i, NONE);
    }

    static boolean pure(SamplerContext c) {
        return c.getField(Blender.CONTEXT_KEY) == null && c.getField(Blender.ALPHA_KEY) == null && c.getField(Blender.OFFSET_KEY) == null;
    }

    /** x and z are multiples of four blocks. */
    public int at(SamplerContext context, int x, int z, long key, Long2IntFunction game) {
        int qx = x >> 2, qz = z >> 2;
        if (qx << 8 >> 8 != qx || qz << 8 >> 8 != qz) return game.get(key);
        for (SamplerContext.CacheCell cell : context.cacheCells) if (cell.buffer != null && cell.volume.indexOfBlock(x, 0, z) != -1) return game.get(key);
        long place = (long) (qx & 0xFFFFFF) << 40 | (long) (qz & 0xFFFFFF) << 16;
        int slot = (qx * 0x9E3779B1 ^ qz * 0x85EBCA77) >>> 18;
        long entry = this.entries.getOpaque(slot);
        if (entry != NONE && (entry & ~0xFFFFL) == place) return (short) entry;
        int level = game.get(key);
        if ((short) level == level) this.entries.setOpaque(slot, place | level & 0xFFFF);
        return level;
    }
}
