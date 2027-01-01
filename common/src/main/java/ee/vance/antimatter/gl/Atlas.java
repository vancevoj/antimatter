package ee.vance.antimatter.gl;

import java.util.Arrays;

/**
 * Knows which moving pictures of the block texture are on the screen. Everything drawn with that texture passes by here with its texture
 * coordinates; land brings a list made when it was built. Pictures nobody sees are not sent to the graphics card, and brought up to date the
 * moment they come into view.
 */
public final class Atlas {
    /** Sends what a picture shows now. */
    public interface Owner { void refresh(int picture); }

    /** The block texture's number in OpenGL, 0 while nothing is watched. */
    private static volatile int texture;
    private static Owner owner;
    private static volatile Grid grid;
    private static long[] seen = new long[0], stale = new long[0], land = new long[0];

    /** Which picture lies where, in squares as large as the smallest one. */
    private static final class Grid {
        final int across, down, words;
        final short[] at;
        Grid(int across, int down, int pictures) { this.across = across; this.down = down; words = pictures + 63 >> 6; at = new short[across * down]; }
    }

    private Atlas() {
    }

    /** places: x, y, width, height per picture, as parts of the whole texture. */
    public static void watch(int t, float[] places, Owner o) {
        int n = places.length / 4;
        float least = 1;
        for (int i = 0; i < n; i++) least = Math.min(least, Math.min(places[i * 4 + 2], places[i * 4 + 3]));
        if (n == 0 || n > 4000 || least < 1 / 2048f) {
            texture = 0;
            grid = null;
            return;
        }
        int size = Math.min(2048, Math.round(1 / least));
        Grid g = new Grid(size, size, n);
        for (int i = 0; i < n; i++) for (int y = Math.round(places[i * 4 + 1] * size); y < Math.round((places[i * 4 + 1] + places[i * 4 + 3]) * size); y++) for (int x = Math.round(places[i * 4] * size); x < Math.round((places[i * 4] + places[i * 4 + 2]) * size); x++) if (x < size && y < size) g.at[y * size + x] = (short) (i + 1);
        seen = new long[g.words];
        stale = new long[g.words];
        land = new long[g.words];
        owner = o;
        grid = g;
        texture = t;
    }

    public static boolean watching() { return texture != 0; }

    /** For land built while nothing was watched: it may show any picture. */
    private static final long[] ANY = new long[0];

    /** {@link #find} for land, which must know when the answer is not known. */
    public static long[] pictures(int[] v, int faces, int size, int uv) { return grid == null ? ANY : find(v, 0, faces, size, uv); }

    /** Both lists in one. */
    public static long[] both(long[] a, long[] b) {
        if (a == null || b == null) return a == null ? b : a;
        if (a.length != b.length) return ANY;
        for (int i = 0; i < a.length; i++) a[i] |= b[i];
        return a;
    }

    /** The pictures on faces of four vertices each, as bits; null when there are none. For any thread. */
    public static long[] find(int[] v, int from, int faces, int size, int uv) {
        Grid g = grid;
        if (g == null) return null;
        long[] bits = null;
        for (int i = 0; i < faces; i++) {
            int o = from + i * size * 4 + uv;
            // the middle of two opposite corners is inside the picture
            float x = (f(v[o]) + f(v[o + size * 2])) * .5f * g.across, y = (f(v[o + 1]) + f(v[o + size * 2 + 1])) * .5f * g.down;
            if (!(x >= 0 && y >= 0 && x < g.across && y < g.down)) continue;
            int p = g.at[(int) y * g.across + (int) x] - 1;
            if (p < 0) continue;
            if (bits == null) bits = new long[g.words];
            bits[p >> 6] |= 1L << p;
        }
        return bits;
    }

    private static float f(int bits) { return Float.intBitsToFloat(bits); }

    /** Before something is drawn with the texture bound to the first unit. */
    static void look(int[] v, int vertices, Layout f) {
        if (texture == 0 || f.texture < 0 || State.want[State.TEX] != texture || (State.want[State.TEX2D] & 1) == 0) return;
        need(find(v, 0, vertices / 4, f.size, f.texture));
    }

    /** These are visible now. */
    private static void need(long[] bits) {
        if (bits == null || bits.length != seen.length) return;
        for (int w = 0; w < bits.length; w++) {
            seen[w] |= bits[w];
            for (long late = bits[w] & stale[w]; late != 0; late &= late - 1) {
                int b = Long.numberOfTrailingZeros(late);
                stale[w] &= ~(1L << b);
                owner.refresh(w * 64 + b); // only real pictures are ever late
            }
        }
    }

    // ---- the land in view

    public static void beginLand() { Arrays.fill(land, 0); }

    public static void land(long[] bits) {
        if (bits == null) return;
        if (bits.length != land.length) Arrays.fill(land, -1);
        else for (int w = 0; w < bits.length; w++) land[w] |= bits[w];
    }

    public static void endLand() { need(land); }

    // ---- once per tick

    /** Whether a picture has been seen since the last tick. */
    public static boolean seen(int picture) { return (seen[picture >> 6] >> picture & 1) != 0; }

    /** It moved on, but was not sent. */
    public static void late(int picture) { stale[picture >> 6] |= 1L << picture; }

    public static void sent(int picture) { stale[picture >> 6] &= ~(1L << picture); }

    /** From here on it counts again who is seen; the land in view stays in view until it is looked for again. */
    public static void tick() { System.arraycopy(land, 0, seen, 0, seen.length); }
}
