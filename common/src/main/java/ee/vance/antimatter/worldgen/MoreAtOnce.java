package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;

/**
 * How many chunks the server loads or makes for its players at the same time. The game allows four, whatever the processor: the next one waits until one of
 * the four and all its neighbours are complete, so most cores rest while the player looks into fog. The order stays the game's (nearest first).
 */
public final class MoreAtOnce {
    private static final int MOST = most(Runtime.getRuntime().availableProcessors());
    /** Set by the server's thread after every tick, read by the queue's thread. */
    private static volatile boolean behind;

    private MoreAtOnce() {
    }

    /** Half as many again as there are threads: a chunk waits for its neighbours now and then. Above 16 nothing got faster with 24 threads. */
    static int most(int threads) {
        return ee.vance.antimatter.plain.Old.clamp(threads * 3L / 2, 4, 16);
    }

    public static int limit(int four) {
        return behind || !Feature.WORLDGEN_MORE.on() ? four : Math.max(four, MOST);
    }

    /** A server that needs most of its 50 ms gets no extra work; it has to be well below before it does again. */
    public static void tick(long averageNanos) {
        if (behind ? averageNanos < 25_000_000L : averageNanos > 40_000_000L) behind = !behind;
    }
}
