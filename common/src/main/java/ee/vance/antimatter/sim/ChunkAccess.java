package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.util.Set;

/**
 * Chunk lookups by block access (feature sim.chunkAccess, T0).
 *
 * <p>Every {@code Level.getBlockState}, {@code getFluidState} and {@code getChunkAt} goes through
 * {@code Level.getChunk(x, z)}, then the chunk source's own small cache (thread check, profiler counters, a 4-entry
 * scan). Redstone, AI and block entities read neighbours in the same chunk many times in a row. Here a level
 * remembers the last chunk it returned on the server thread and returns it again for the same coordinates as long as
 * the chunk source's cache is unchanged (an epoch moved by its only two writers, {@code storeInCache} and
 * {@code clearCache}). In that state vanilla's lookup is a cache hit for the same entry: same chunk, no side effects
 * (a miss would add a ticket, which is why nothing is remembered across a cache change).
 */
public final class ChunkAccess {
    private static int state;
    public static long hits, misses;

    /** What the patch adds to the tickets of a level: a number that moves when tickets are taken away or grow older. */
    public interface Tickets {
        long am$removals();
    }

    private ChunkAccess() {
    }

    public static boolean ready() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.SIM_CHUNK_ACCESS.on();
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            String who = ForeignMixins.touching("net.minecraft.world.level.Level", Set.of("getChunk", "getChunkSource"));
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.server.level.ServerLevel", Set.of("getChunk", "getChunkSource"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.server.level.ServerChunkCache", Set.of("getChunk", "storeInCache", "clearCache"));
            }
            if (who != null) {
                Guard.disable(Feature.SIM_CHUNK_ACCESS, "another mod owns chunk lookups (" + who + ")");
                s = -1;
            } else {
                Log.info("sim.chunkAccess: levels remember their last chunk while the chunk cache is unchanged");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_CHUNK_ACCESS, t);
            s = -1;
        }
        state = s;
        return s;
    }

    /** What the mixin adds to ServerChunkCache. */
    public interface Epoch {
        int am$epoch();

        Thread am$mainThread();
    }
}
