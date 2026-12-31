package ee.vance.antimatter.land;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;

/**
 * All columns of one dimension that are known: what somebody has seen, and what was computed from the seed. Memory, then
 * disk, then the seed is asked. What was seen always wins, so buildings stay where they are and look as they do.
 * An array that was handed out is never written again: a change makes a new one.
 */
public final class LandStore {
    /** Fills the columns of a piece that are 0. Does nothing where the land cannot be computed (on a server). */
    public interface Maker {
        void fill(long key, long[] columns);
    }

    public static final Maker NONE = (key, columns) -> {
    };
    private static final int N = LandKey.SIZE;
    private final LandFiles files;
    private final Object[] locks = new Object[256];
    private final Map<Long, long[]> memory;
    private final Set<Long> toLift = new HashSet<>();
    /** Pieces with guessed columns that somebody asked for, and the round in which they were painted last, -1: in no round of this session. */
    private final Map<Long, Integer> guessed = new java.util.concurrent.ConcurrentHashMap<>();
    /** Counts how often a biome has become known. */
    private volatile int round;

    public LandStore(LandFiles files, int kept) {
        this.files = files;
        Arrays.setAll(locks, i -> new Object());
        memory = new LinkedHashMap<>(256, .75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, long[]> e) {
                return size() > kept;
            }
        };
    }

    /** The columns of a piece, 32 by 32, x running fastest. 0 where nobody knows. */
    public long[] columns(long key, Maker maker) {
        synchronized (lock(key)) {
            long[] c = known(key);
            if (maker == NONE) return c;
            boolean stored = guessed(c);
            if (!holes(c)) {
                if (stored) guessed.putIfAbsent(key, -1);
                return c;
            }
            int now = round;
            long[] full = c.clone();
            maker.fill(key, full);
            if (guessed(full)) guessed.putIfAbsent(key, stored ? -1 : now);
            if (Arrays.equals(c, full)) return c;
            keep(key, full);
            return full;
        }
    }

    /** A biome has become known: what was painted with a guess may look different now. */
    public void learned() {
        round++;
    }

    /** Pieces worth painting again. {@code shown}: whether anybody looks at a piece; the others are forgotten until somebody asks for them again. */
    public java.util.List<Long> guessed(java.util.function.LongPredicate shown) {
        java.util.List<Long> out = new java.util.ArrayList<>();
        int now = round;
        for (var it = guessed.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (!shown.test(e.getKey())) it.remove();
            else if (e.getValue() != now) out.add(e.getKey());
        }
        return out;
    }

    /**
     * Paints the guessed columns of a piece again. What was seen is never touched, and where the generator gives no answer the old
     * column stays.
     *
     * @param changed gets the pieces whose picture is another one now
     */
    public void paint(long key, Maker maker, LongConsumer changed) {
        boolean other = false;
        synchronized (lock(key)) {
            int now = round;
            long[] c = known(key), full = c.clone();
            for (int i = 0; i < full.length; i++) if (LandColumn.guessed(c[i]) && !LandColumn.seen(c[i])) full[i] = 0;
            maker.fill(key, full);
            for (int i = 0; i < full.length; i++) {
                if (full[i] == 0) full[i] = c[i];
                other |= LandColumn.look(full[i]) != LandColumn.look(c[i]);
            }
            if (guessed(full)) guessed.put(key, now);
            else guessed.remove(key);
            if (!Arrays.equals(c, full)) keep(key, full);
        }
        if (other) touch(key, changed);
    }

    private static boolean guessed(long[] c) {
        for (long v : c) if (LandColumn.guessed(v)) return true;
        return false;
    }

    /** With one column of every neighbour around them, as the mesher wants them. */
    public long[] withRim(long key, Maker maker) {
        int level = LandKey.level(key), x = LandKey.x(key), z = LandKey.z(key), r = LandMesher.RIM;
        long[] c = columns(key, maker), out = new long[r * r];
        for (int i = 0; i < N; i++) System.arraycopy(c, i * N, out, (i + 1) * r + 1, N);
        long[] north = columns(LandKey.of(level, x, z - 1), maker), south = columns(LandKey.of(level, x, z + 1), maker);
        System.arraycopy(north, (N - 1) * N, out, 1, N);
        System.arraycopy(south, 0, out, (r - 1) * r + 1, N);
        long[] west = columns(LandKey.of(level, x - 1, z), maker), east = columns(LandKey.of(level, x + 1, z), maker);
        for (int i = 0; i < N; i++) {
            out[(i + 1) * r] = west[i * N + N - 1];
            out[(i + 1) * r + r - 1] = east[i * N];
        }
        return out;
    }

    /**
     * A chunk was seen.
     *
     * @param chunk   its 16 by 16 columns, x running fastest, all known
     * @param changed gets the pieces whose picture is another one now
     */
    public void seen(int chunkX, int chunkZ, long[] chunk, LongConsumer changed) {
        long key = LandKey.of(0, chunkX >> 1, chunkZ >> 1);
        int x0 = (chunkX & 1) * 16, z0 = (chunkZ & 1) * 16;
        synchronized (lock(key)) {
            long[] old = known(key), c = old.clone();
            boolean other = false;
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int at = (z0 + z) * N + x0 + x;
                    long v = LandColumn.markSeen(chunk[z * 16 + x]);
                    other |= LandColumn.look(c[at]) != LandColumn.look(v);
                    c[at] = v;
                }
            }
            if (Arrays.equals(old, c)) return;
            keep(key, c);
            if (!other) return;
        }
        touch(key, changed);
        synchronized (toLift) {
            toLift.add(key);
        }
    }

    /** Whether anything is known of a piece. */
    public boolean any(long key) {
        synchronized (lock(key)) {
            for (long v : known(key)) if (v != 0) return true;
            return false;
        }
    }

    /** Whether every column of a piece is known. */
    public boolean whole(long key) {
        synchronized (lock(key)) {
            return !holes(known(key));
        }
    }

    /** Says whether a chunk is loaded. */
    public interface Held {
        boolean test(int chunkX, int chunkZ);
    }

    /**
     * A piece somebody else has seen, at its own level. {@code columns}: 0 where they know nothing. What this game has seen itself in chunks that
     * are here now is newer. {@code rest} may fill what is still open.
     */
    public void take(long key, long[] columns, Held held, java.util.function.Consumer<long[]> rest, LongConsumer changed) {
        int level = LandKey.level(key), x0 = LandKey.x(key) * N << level, z0 = LandKey.z(key) * N << level;
        boolean other = false;
        synchronized (lock(key)) {
            long[] old = known(key), c = old.clone();
            for (int i = 0; i < c.length; i++) {
                if (columns[i] == 0 || level <= LandView.CUT_LEVEL && LandColumn.seen(c[i]) && held.test(x0 + (i % N << level) >> 4, z0 + (i / N << level) >> 4)) continue;
                c[i] = columns[i];
            }
            rest.accept(c);
            LandTree.grow(level, c);
            if (Arrays.equals(old, c)) return;
            for (int i = 0; i < c.length && !other; i++) other = LandColumn.look(c[i]) != LandColumn.look(old[i]);
            keep(key, c);
        }
        if (other) touch(key, changed);
    }

    /** How many of a chunk's columns are on disk as seen, and how many of those are as high as now. */
    public int[] compare(int chunkX, int chunkZ, long[] chunk) {
        long key = LandKey.of(0, chunkX >> 1, chunkZ >> 1);
        long[] c;
        synchronized (lock(key)) {
            c = known(key);
        }
        int seen = 0, same = 0;
        for (int i = 0; i < 256; i++) {
            long old = c[((chunkZ & 1) * 16 + i / 16) * N + (chunkX & 1) * 16 + i % 16];
            if (!LandColumn.seen(old)) continue;
            seen++;
            if (Math.abs(LandColumn.top(old) - LandColumn.top(chunk[i])) <= 2) same++;
        }
        return new int[]{seen, same};
    }

    /** Carries what was seen up to the coarser levels. A worker does this now and then for all chunks at once. */
    public void lift(LongConsumer changed) {
        Set<Long> level;
        synchronized (toLift) {
            if (toLift.isEmpty()) return;
            level = new HashSet<>(toLift);
            toLift.clear();
        }
        for (int l = 0; l < LandKey.TOP_LEVEL && !level.isEmpty(); l++) {
            Set<Long> above = new HashSet<>();
            for (long key : level) if (lift(key, changed)) above.add(LandKey.parent(key));
            level = above;
        }
    }

    private boolean lift(long key, LongConsumer changed) {
        long[] fine;
        synchronized (lock(key)) {
            fine = known(key);
        }
        long parent = LandKey.parent(key);
        int x0 = (LandKey.x(key) & 1) * N / 2, z0 = (LandKey.z(key) & 1) * N / 2;
        synchronized (lock(parent)) {
            long[] old = known(parent), c = old.clone();
            boolean other = false;
            for (int z = 0; z < N / 2; z++) {
                for (int x = 0; x < N / 2; x++) {
                    int f = z * 2 * N + x * 2, at = (z0 + z) * N + x0 + x;
                    long v = LandColumn.merge(fine[f], fine[f + 1], fine[f + N], fine[f + N + 1], LandKey.level(parent));
                    if (!LandColumn.seen(v)) continue;
                    other |= LandColumn.look(c[at]) != LandColumn.look(v);
                    c[at] = v;
                }
            }
            if (Arrays.equals(old, c)) return false;
            keep(parent, c);
            if (!other) return false;
        }
        touch(parent, changed);
        return true;
    }

    /** A piece's edge is part of its neighbours' picture. */
    private static void touch(long key, LongConsumer changed) {
        int level = LandKey.level(key), x = LandKey.x(key), z = LandKey.z(key);
        changed.accept(key);
        changed.accept(LandKey.of(level, x - 1, z));
        changed.accept(LandKey.of(level, x + 1, z));
        changed.accept(LandKey.of(level, x, z - 1));
        changed.accept(LandKey.of(level, x, z + 1));
    }

    long[] known(long key) {
        synchronized (memory) {
            long[] c = memory.get(key);
            if (c != null) return c;
        }
        long[] c = files.read(key);
        if (c == null) c = new long[LandKey.COLUMNS];
        LandTree.grow(LandKey.level(key), c);
        synchronized (memory) {
            memory.put(key, c);
        }
        return c;
    }

    private void keep(long key, long[] c) {
        files.write(key, c);
        synchronized (memory) {
            memory.put(key, c);
        }
    }

    private static boolean holes(long[] c) {
        for (long v : c) if (v == 0) return true;
        return false;
    }

    private Object lock(long key) {
        return locks[(int) (key * 0x9E3779B97F4A7C15L >>> 56)];
    }

    public void save() {
        files.save();
    }
}
