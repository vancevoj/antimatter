package rip.antimatter.land;

import rip.antimatter.core.Log;

import java.io.File;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The real chunks in the middle of what somebody looks at closely: with everything that was built there, as it lies on the disk of an own world. They are only looked at, nothing in
 * them lives or is ticked, and the game knows nothing of them. They stand in the place of the land's pieces there, and are gone again a moment after the zoom.
 */
final class LandFocus {
    /** From this many pixels for a block on its picture is seen. */
    private static final double LARGE = 4;
    private static final long KEPT = 2_000_000_000L, MB = 1L << 20;

    interface Pieces {
        /** Its lowest and highest place, or null when it is not there. */
        int[] heights(long key);

        int upload(int[] data, int words);

        void free(int buffer);
    }

    /** A piece of two by two chunks. */
    static final class Near {
        final long key;
        private boolean making;
        /** Nobody was there, or not everywhere: the land stays. */
        private volatile boolean none;
        private volatile boolean ready;
        private long used;
        final int[] buffers = new int[2], corners = new int[2];
        private long bytes;

        private Near(long key) {
            this.key = key;
        }
    }

    private final File world;
    private final boolean daylight;
    private final Map<Long, Near> near = new ConcurrentHashMap<>();
    /** Neighbours need the same chunks. Not more of them than that: they are large. Under its own lock. */
    private final Map<Long, LandSaved[]> saved = new LinkedHashMap<Long, LandSaved[]>(256, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, LandSaved[]> e) { return size() > 160; }
    };
    private final ConcurrentLinkedQueue<LandClose.Made> made = new ConcurrentLinkedQueue<>();
    /** Ones whose models the thread that draws has to make. */
    private final ConcurrentLinkedQueue<LandClose> waiting = new ConcurrentLinkedQueue<>();
    private LandModels own;
    private volatile Near[] wanted = {};
    private final int most;
    private final long room;
    private long lastUsed, bytes;
    private volatile boolean closed;
    private boolean told;
    private static volatile boolean moving;

    /** @param world where its files are */
    LandFocus(File world, boolean daylight, boolean shared) {
        this.world = world;
        this.daylight = daylight;
        most = shared ? 32 : 128;
        room = (shared ? 48 : 192) * MB;
    }

    /** Flowing water, lava and fire flow as far away as they are seen. */
    public static boolean moving() {
        return moving;
    }

    // ---- the thread that draws

    /** Another choice of what is looked at. {@code scope} null: nobody looks closely. */
    void look(long now, LandScope scope, long[] shown, Pieces pieces, double x, double y, double z, int chunks) {
        if (scope == null) {
            wanted = new Near[0];
            if (!near.isEmpty() && now - lastUsed > KEPT) clear(pieces);
            return;
        }
        if (near.isEmpty()) LandModels.forget();
        lastUsed = now;
        long[] order = new long[shown.length];
        int n = 0, real = (chunks + 2) * 16;
        for (int i = 0; i < shown.length; i++) {
            if (LandKey.level(shown[i]) != 0) continue;
            int[] h = pieces.heights(shown[i]);
            if (h == null) continue;
            double x0 = LandKey.x(shown[i]) * 32 - x, z0 = LandKey.z(shown[i]) * 32 - z;
            if (x0 < real && x0 + 32 > -real && z0 < real && z0 + 32 > -real) continue;
            double dx = x0 + 16, dy = Math.max(h[0] - y, Math.min(0, h[1] - y)), dz = z0 + 16, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (scope.perBlock < LARGE * d || !scope.sees(x0, h[0] - 8 - y, z0, 32, h[1] + 8 - y)) continue;
            order[n++] = (long) ((1 - scope.middle(dx, dy, dz)) * (1 << 30)) << 32 | i;
        }
        Arrays.sort(order, 0, n);
        Near[] out = new Near[Math.min(n, most)];
        for (int i = 0; i < out.length; i++) {
            long key = shown[(int) order[i]];
            Near e = near.get(key);
            if (e == null) near.put(key, e = new Near(key));
            e.used = now;
            out[i] = e;
        }
        wanted = out;
        if (near.size() > most * 2) leave(pieces, now - KEPT, Long.MAX_VALUE);
    }

    /** Those nobody has looked at since then go, until so many bytes are free again. */
    private void leave(Pieces pieces, long since, long enough) {
        long goal = bytes - enough;
        for (Iterator<Near> it = near.values().iterator(); it.hasNext() && (bytes > goal || enough == Long.MAX_VALUE); ) {
            Near e = it.next();
            if (e.used >= since) continue;
            free(pieces, e);
            it.remove();
        }
    }

    /** What stands for this piece of the land, or null. */
    Near of(long key) {
        Near n = near.isEmpty() ? null : near.get(key);
        return n != null && n.ready ? n : null;
    }

    boolean any() {
        return bytes > 0;
    }

    /** One of these two by two chunks is drawn, where the land would be. */
    boolean chunk(int x, int z) {
        return of(LandKey.of(0, x >> 1, z >> 1)) != null;
    }

    /** Finished ones go to the graphics card. */
    void place(Pieces pieces, long start, long time) {
        while (System.nanoTime() - start < time) {
            LandClose c = waiting.peek();
            if (c != null) {
                Near n = near.get(c.key);
                if (n == null) waiting.poll(); // nobody looks there any more
                else {
                    if (own == null) own = LandModels.make();
                    try {
                        if (!c.models(own, start + time)) return;
                        made.add(c.finish());
                    } catch (RuntimeException | LinkageError broken) {
                        failed(n, broken);
                    }
                    waiting.poll();
                }
            }
            LandClose.Made m = made.poll();
            if (m == null) {
                if (c == null) return;
                continue;
            }
            Near n = near.get(m.key);
            if (n == null || n.ready) continue;
            if (bytes + m.bytes() > room) leave(pieces, lastUsed, bytes + m.bytes() - room);
            if (bytes + m.bytes() > room) { // what is in the middle came first
                n.none = true;
                continue;
            }
            for (int part = 0; part < 2; part++) {
                n.corners[part] = m.words[part] / LandClose.WORDS;
                if (n.corners[part] > 0) n.buffers[part] = pieces.upload(m.data[part], m.words[part]);
            }
            n.bytes = m.bytes();
            bytes += n.bytes;
            n.ready = moving = true;
            if (!told) {
                told = true;
                Log.info("Distant land: real chunks from the disk where one looks closely");
            }
        }
    }

    private void free(Pieces pieces, Near n) {
        for (int part = 0; part < 2; part++) if (n.buffers[part] != 0) pieces.free(n.buffers[part]);
        if (n.ready) bytes -= n.bytes;
        n.ready = false;
    }

    private void clear(Pieces pieces) {
        for (Near n : near.values()) free(pieces, n);
        near.clear();
        synchronized (saved) {
            saved.clear();
        }
        waiting.clear();
        made.clear();
        moving = false;
    }

    /** The thread that draws, at the end. */
    void close(Pieces pieces) {
        closed = true;
        wanted = new Near[0];
        clear(pieces);
    }

    // ---- the workers

    private LandSaved chunkAt(int x, int z) {
        long key = (long) x << 32 | z & 0xffffffffL;
        LandSaved[] c;
        synchronized (saved) {
            c = saved.get(key);
        }
        if (c == null) {
            c = new LandSaved[]{LandSaved.read(world, x, z, daylight)};
            synchronized (saved) {
                saved.put(key, c);
            }
        }
        return c[0];
    }

    private void failed(Near n, Throwable broken) {
        n.none = true;
        Log.warn("Distant land keeps a place as it is: " + (broken.getCause() != null ? broken.getCause() : broken));
    }

    /** One piece, the most looked at first. False: nothing to do. {@code models}: this worker's own, or nothing in it yet. */
    boolean work(LandModels[] models) {
        if (made.size() + waiting.size() > 12) return false;
        for (Near n : wanted) {
            if (n.ready || n.none) continue;
            synchronized (n) {
                if (n.making) continue;
                n.making = true;
            }
            int cx = LandKey.x(n.key) * 2 - 1, cz = LandKey.z(n.key) * 2 - 1;
            LandSaved[] chunks = new LandSaved[16];
            // The ring around it only says what hides what. Where nobody was there is nothing to hide.
            for (int i : new int[]{5, 6, 9, 10}) if ((chunks[i] = chunkAt(cx + (i & 3), cz + (i >> 2))) == null) n.none = true;
            if (n.none) return true;
            for (int i = 0; i < 16; i++) {
                if (chunks[i] == null) chunks[i] = chunkAt(cx + (i & 3), cz + (i >> 2));
                if (chunks[i] == null) chunks[i] = chunks[(i >> 2 < 2 ? 1 : 2) * 4 + ((i & 3) < 2 ? 1 : 2)];
            }
            try {
                LandClose c = new LandClose(n.key, chunks);
                c.prepare();
                if (LandModels.ANYWHERE) {
                    if (models[0] == null) models[0] = LandModels.make();
                    c.models(models[0], Long.MAX_VALUE);
                    if (!closed) made.add(c.finish());
                } else if (!closed) waiting.add(c);
            } catch (RuntimeException | LinkageError broken) {
                failed(n, broken);
            }
            return true;
        }
        return false;
    }
}
