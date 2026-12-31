package ee.vance.antimatter.worldgen.noise;

import java.util.BitSet;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

/**
 * The caches of a chunk that the game would have filled while it worked out a function and that a plan left empty. The game reads them later only
 * when a data pack asks such a function at a single block (its own data never does), and then a cached value can differ from a fresh one in the last
 * bit. So the first such question makes up for it: the function once more the game's way, in a place of its own, and its caches moved over.
 * One entry per function, the latest first.
 */
public final class Skipped {
    private BitSet caches;
    private boolean own;
    private final DensitySampler game;
    private final DensityVolume volume;
    private Skipped older;

    private Skipped(BitSet caches, DensitySampler game, DensityVolume volume, Skipped older) {
        this.caches = caches;
        this.game = game;
        this.volume = volume;
        this.older = older;
    }

    static void note(SamplerContext context, Plan plan, DensitySampler game, DensityVolume volume) {
        if (!plan.hidden.isEmpty()) context.antimatter$skipped = new Skipped(plan.hidden, game, volume, (Skipped) context.antimatter$skipped);
    }

    private void forget(int id) {
        if (!this.caches.get(id)) return;
        if (!this.own) {
            this.caches = (BitSet) this.caches.clone();
            this.own = true;
        }
        this.caches.clear(id);
    }

    /** A single block of cache id is asked. */
    public static void point(SamplerContext context, int id) {
        Skipped before = null;
        for (Skipped s = (Skipped) context.antimatter$skipped; s != null; s = s.older) {
            if (!s.caches.get(id)) {
                before = s;
                continue;
            }
            if (before == null) context.antimatter$skipped = s.older;
            else before.older = s.older;
            if (s.makeUp(context, id)) return;
        }
    }

    private boolean makeUp(SamplerContext context, int asked) {
        SamplerContext other = SamplerContext.builder().setUserFields(context.userFields).enableCaches().build();
        this.game.sampleVolume(other, DensityBuffer.createUnpooled(this.volume.size()), this.volume);
        SamplerContext.CacheCell[] from = other.cacheCells;
        boolean found = false;
        for (int i = this.caches.nextSetBit(0); i >= 0 && i < from.length; i = this.caches.nextSetBit(i + 1)) {
            if (from[i].buffer == null) continue;
            SamplerContext.CacheCell to = context.getCacheCell(i);
            if (to.buffer != null) to.buffer.close();
            to.buffer = from[i].buffer;
            to.volume = from[i].volume;
            for (Skipped s = this.older; s != null; s = s.older) s.forget(i);
            found |= i == asked;
        }
        return found;
    }

    /** A volume of cache id is asked: from now on this cache is what the game has, whatever it was before. */
    public static void volume(SamplerContext context, int id) {
        for (Skipped s = (Skipped) context.antimatter$skipped; s != null; s = s.older) s.forget(id);
    }
}
