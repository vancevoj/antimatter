package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;

/**
 * How many sections build at once (terrain.builders). Vanilla starts a build whenever a buffer pack is free, and it
 * has one pack per hardware thread: on a 4 core / 8 thread laptop eight builders plus the integrated server and the
 * render thread fight for eight threads, and frames stutter while terrain loads. With the cap, at most
 * {@code threads - 2} builds run on machines up to 8 hardware threads (one thread left for the render thread, one for
 * the server); bigger machines keep vanilla's behavior. Only timing changes, never what is drawn once built.
 * Override: {@code -Dantimatter.terrain.builders=N}.
 */
public final class Builders {
    private static int total = -1;
    private static int cap = -1;

    private Builders() {
    }

    /** Called from the build scheduler (mailbox thread): true = start nothing now. */
    public static boolean hold(int freePacks) {
        if (!Feature.TERRAIN_BUILDERS.on()) {
            return false;
        }
        if (freePacks > total) {
            total = freePacks; // all packs are free at the start
        }
        if (cap < 0) {
            int threads = Runtime.getRuntime().availableProcessors();
            int forced = Integer.getInteger("antimatter.terrain.builders", 0);
            cap = forced > 0 ? forced : threads <= 8 ? Math.max(1, threads - 2) : Integer.MAX_VALUE;
            Log.info("Terrain: section builders " + (cap == Integer.MAX_VALUE ? "uncapped" : "capped at " + cap) + " (" + threads + " hardware threads)");
        }
        return total - freePacks >= cap;
    }
}
