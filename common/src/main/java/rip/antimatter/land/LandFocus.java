package rip.antimatter.land;

import org.lwjgl.system.MemoryUtil;
import rip.antimatter.api.LandBridge;
import rip.antimatter.core.Log;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.machine.Machine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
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

    /** A piece of two by two chunks. */
    static final class Near {
        final long key;
        /** Kept from worker to worker: the chunks that are still being read. */
        private LandSaved.Coming[] chunks;
        private boolean making;
        /** Nobody was there, or not everywhere: the land stays. */
        volatile boolean none;
        volatile boolean ready;
        long used;
        // ---- on the graphics card
        LandBridge.Mesh solid, clear;
        Object buffer, through;
        int solids, clears;
        long bytes;
        private Object[] moving;

        Near(long key) {
            this.key = key;
        }
    }

    private final LandWorld world;
    private final LandBridge.Painter painter;
    private final Map<Long, Near> near = new ConcurrentHashMap<>();
    /** Neighbours need the same chunks. Not more of them than that: they are large. Under its own lock. */
    private final Map<Long, LandSaved.Coming> saved = new LinkedHashMap<>(256, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, LandSaved.Coming> e) {
            return size() > 160;
        }
    };
    private final ConcurrentLinkedQueue<LandClose.Made> made = new ConcurrentLinkedQueue<>();
    private volatile Near[] wanted = {};
    private final int most = Machine.gpuKind == HardwareDefaults.GpuKind.DISCRETE ? 128 : 32;
    private final long room = (Machine.gpuKind == HardwareDefaults.GpuKind.DISCRETE ? 192 : 48) * MB;
    private final List<Object> moving = new ArrayList<>();
    private long lastUsed, bytes;
    private volatile boolean closed;
    private boolean told;

    LandFocus(LandWorld world, LandBridge.Painter painter) {
        this.world = world;
        this.painter = painter;
    }

    // ---- the thread that draws

    /**
     * Another choice of what is looked at.
     *
     * @param scope  null: nobody looks closely
     * @param pieces what of the land is in view
     * @return some are gone: what is drawn has to be chosen again
     */
    boolean look(long now, LandScope scope, LandPiece[] pieces, double x, double y, double z) {
        if (scope == null || !world.keepsChunks() || painter != null && !painter.real()) {
            wanted = new Near[0];
            if (near.isEmpty() || now - lastUsed <= KEPT) return false;
            clear();
            return true;
        }
        lastUsed = now;
        double[] how = new double[pieces.length];
        long[] order = new long[pieces.length];
        int n = 0;
        for (int i = 0; i < pieces.length; i++) {
            LandPiece p = pieces[i];
            if (p.level != 0 || p.covered) continue;
            double dx = p.x + 16 - x, dy = Math.max(p.low - y, Math.min(0, p.high - y)), dz = p.z + 16 - z, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (scope.perBlock < LARGE * d || !scope.sees(p.x - x, p.low - 8 - y, p.z - z, 32, p.high + 8 - y)) continue;
            how[i] = scope.middle(dx, dy, dz);
            order[n++] = (long) ((1 - how[i]) * (1 << 30)) << 32 | i;
        }
        Arrays.sort(order, 0, n);
        Near[] out = new Near[Math.min(n, most)];
        for (int i = 0; i < out.length; i++) {
            out[i] = near.computeIfAbsent(pieces[(int) order[i]].piece(), Near::new);
            out[i].used = now;
        }
        wanted = out;
        return near.size() > most * 2 && leave(now - KEPT, Long.MAX_VALUE);
    }

    /** Those nobody has looked at since then go, until so many bytes are free again. */
    private boolean leave(long since, long enough) {
        long goal = bytes - enough;
        boolean any = false;
        for (Iterator<Near> it = near.values().iterator(); it.hasNext() && (bytes > goal || enough == Long.MAX_VALUE); ) {
            Near e = it.next();
            if (e.used >= since) continue;
            free(e);
            it.remove();
            any = true;
        }
        return any;
    }

    /** These are drawn in this frame, {@code n} of them, {@code other} ones than in the last. Flowing water and lava then flow as far away as they are seen. */
    void drawn(Near[] close, int n, boolean other) {
        if (other) {
            moving.clear();
            for (int i = 0; i < n; i++) if (close[i].moving != null) for (Object s : close[i].moving) if (!moving.contains(s)) moving.add(s);
        }
        if (!moving.isEmpty()) LandModels.seen(moving);
    }

    /** What stands for this piece of the land, or null. */
    Near of(long key) {
        Near n = near.isEmpty() ? null : near.get(key);
        return n != null && n.ready ? n : null;
    }

    /** Finished ones go to the graphics card. True when there was one. */
    boolean place(LandDraw draw, long start, long time) {
        boolean any = false;
        LandClose.Made m;
        while (System.nanoTime() - start < time && (m = made.poll()) != null) {
            try {
                Near n = near.get(m.key());
                if (n == null || n.ready) continue;
                if (bytes + m.bytes() > room) any |= leave(lastUsed, bytes + m.bytes() - room);
                if (bytes + m.bytes() > room || painter == null && !draw.takes(Math.max(m.solids(), m.clears()))) { // what is in the middle came first
                    n.none = true;
                    continue;
                }
                n.solids = m.solids();
                n.clears = m.clears();
                n.bytes = m.bytes();
                n.moving = m.moving();
                if (painter != null) {
                    if (n.solids > 0) (n.solid = painter.mesh()).upload(m.solid().duplicate().flip().order(m.solid().order()), n.solids);
                    if (n.clears > 0) (n.clear = painter.mesh()).upload(m.clear().duplicate().flip().order(m.clear().order()), n.clears);
                } else {
                    if (n.solids > 4) n.buffer = draw.close(m.solid());
                    if (n.clears > 4) n.through = draw.close(m.clear());
                }
                bytes += n.bytes;
                n.ready = any = true;
                if (!told) {
                    told = true;
                    Log.info("Distant land: real chunks from the disk where one looks closely");
                }
            } finally {
                m.free();
            }
        }
        return any;
    }

    private void free(Near n) {
        if (n.solid != null) n.solid.close();
        if (n.clear != null) n.clear.close();
        LandDraw.free(n.buffer);
        LandDraw.free(n.through);
        n.solid = n.clear = null;
        n.buffer = n.through = null;
        if (n.ready) bytes -= n.bytes;
        n.ready = false;
    }

    private void clear() {
        for (Near n : near.values()) free(n);
        near.clear();
        synchronized (saved) {
            saved.clear();
        }
        for (LandClose.Made m; (m = made.poll()) != null; ) m.free();
    }

    /** The thread that draws, at the end. */
    void close() {
        closed = true;
        clear();
    }

    // ---- the workers

    /** One piece, the most looked at first. False: nothing to do. */
    boolean work() {
        if (made.size() > 24) return false;
        for (Near n : wanted) {
            if (n.ready || n.none) continue;
            LandSaved[] chunks = new LandSaved[16];
            synchronized (n) {
                if (n.making) continue;
                if (n.chunks == null) {
                    n.chunks = new LandSaved.Coming[16];
                    int cx = LandKey.x(n.key) * 2 - 1, cz = LandKey.z(n.key) * 2 - 1;
                    for (int i = 0; i < 16; i++) {
                        int x = cx + (i & 3), z = cz + (i >> 2);
                        synchronized (saved) {
                            n.chunks[i] = saved.computeIfAbsent(LandKey.of(0, x, z), k -> world.saved(x, z));
                        }
                    }
                    return true;
                }
                boolean here = true;
                for (LandSaved.Coming c : n.chunks) here &= c.here();
                if (!here) continue;
                n.making = true;
                for (int i = 0; i < 16; i++) chunks[i] = n.chunks[i].get();
                n.chunks = new LandSaved.Coming[0];
            }
            // The ring around it only says what hides what. Where nobody was there is nothing to hide.
            for (int i : new int[]{5, 6, 9, 10}) if (chunks[i] == null) n.none = true;
            if (n.none) return true;
            for (int i = 0; i < 16; i++) if (chunks[i] == null) chunks[i] = chunks[(i >> 2 < 2 ? 1 : 2) * 4 + ((i & 3) < 2 ? 1 : 2)];
            LandClose.Made m = LandClose.make(n.key, chunks, painter == null || painter.skyLow(), painter != null);
            if (closed) m.free();
            else made.add(m);
            return true;
        }
        return false;
    }
}
