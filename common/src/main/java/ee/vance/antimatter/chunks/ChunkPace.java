package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Feature;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A server sends the chunks a moving player needs once per tick, several at a time, and the game puts all of them in
 * place in the next frame: at high frame rates that one frame takes many times as long as its neighbours. Here every
 * frame gets its share, so that the chunks of one tick are through within 20 ms, long before the next ones come. Same
 * packets, same order: what stands behind a chunk that waits, waits with it. From 100 frames a second down, and while a
 * world is still loading, nothing changes. The light that belongs to the chunks follows in the same way.
 */
public final class ChunkPace {
    /** Until then what came is through. */
    private static final long SPREAD = 20_000_000L, LIGHT = 12_000_000L;
    /** Chunks that came and were not put in place yet. */
    private static final AtomicInteger WAITING = new AtomicInteger();

    /** The usual frame, when this one began, since when chunks wait, when the last frame stopped. */
    private static long frame, begun, since, stopped;
    /** What this frame may still take. */
    private static int share = Integer.MAX_VALUE;
    private static long chunks, frames, split, held;

    private ChunkPace() {
    }

    /** Network thread: a packet with a chunk is about to stand in line. */
    public static void came() {
        WAITING.incrementAndGet();
    }

    /** The line was thrown away: a world was left. */
    public static void gone() {
        WAITING.set(0);
    }

    /**
     * Render thread: a frame begins to work through its packets. {@code whole}: the world is still loading, nothing is spread.
     * How long the chunks stood since the last frame, in nanoseconds: the game measures how long it takes for one and tells
     * the server, and this pause is not part of that.
     */
    public static long begin(boolean whole) {
        long now = System.nanoTime(), pause = 0;
        frame = usual(frame, now - begun);
        begun = now;
        if (stopped == 0) since = 0;
        else {
            pause = now - stopped;
            held += pause;
            stopped = 0;
        }
        int waiting = WAITING.get();
        share = waiting > 1 && !whole && Feature.CHUNK_PACE.on() ? share(waiting, since == 0 ? SPREAD : since + SPREAD - now, frame) : Integer.MAX_VALUE;
        return pause;
    }

    /** The frame is through with its packets. Who asks for all of them at another time gets all. */
    public static void end() {
        share = Integer.MAX_VALUE;
    }

    /** A chunk is next in line. Whether the frame stops before it. */
    public static boolean enough() {
        if (share > 0) return false;
        if (stopped == 0) {
            stopped = System.nanoTime();
            frames++;
            if (since == 0) {
                since = begun;
                split++;
            }
        }
        return true;
    }

    /** A chunk is taken out of the line. */
    public static void taken() {
        if (share != Integer.MAX_VALUE && share > 0) share--;
        if (WAITING.get() > 0) WAITING.decrementAndGet();
        chunks++;
    }

    /** How many of the waiting light updates this frame takes; the game itself would take {@code own}. */
    public static int lights(int waiting, int own) {
        return Feature.CHUNK_PACE.on() ? Math.min(own, share(waiting, LIGHT, frame)) : own;
    }

    /** An even share of what waits for every frame there is time for; everything, when that is fewer than two. */
    static int share(int waiting, long left, long frame) {
        if (frame <= 0 || left < 2 * frame) return Integer.MAX_VALUE;
        long n = left / frame;
        return (int) Math.max(1, (waiting + n - 1) / n);
    }

    /** Follows the frame time; one long frame does not count for more than two. */
    static long usual(long before, long took) {
        if (took <= 0 || took > 1_000_000_000L) return before;
        return before == 0 ? took : before + (Math.min(took, 2 * before) - before) / 8;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Chunks in steps: %d put in place, %d times over several frames (%d frames left some for the next, %.1f ms each)", chunks, split, frames, frames == 0 ? 0 : held / 1e6 / frames);
    }
}
