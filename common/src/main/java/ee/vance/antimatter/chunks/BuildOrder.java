package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.PriorityQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.PriorityBlockingQueue;

/**
 * Section build order (feature {@code chunks.buildOrder}). Vanilla keeps two queues: first meshes of new terrain in
 * arrival order (FIFO, so terrain scheduled a second ago, now behind the player, builds before what is in front of
 * him now) and rebuilds sorted by the distance the section had when it was scheduled. Cancelled tasks (a section
 * scheduled again, or moved) stay in both queues and still go through a worker and a buffer pack.
 *
 * <p>Here both queues are replaced by the same structure with vanilla's interface:
 * <ul>
 *   <li>Each pick goes to the section in this frame's view frustum that is nearest to the camera now; sections out of
 *       view come after all sections in view.</li>
 *   <li>Vanilla's interleave of the two queues stays (two rebuilds, then one first mesh), except that work out of
 *       view yields to work in view in the other queue.</li>
 *   <li>Cancelled tasks are dropped instead of run (merges a section scheduled twice into its live task).</li>
 * </ul>
 * Only the order of builds changes, never what a build produces, and every task still runs (out of view work runs
 * once nothing in view waits). Off: the same structure hands tasks out in vanilla's order.
 *
 * <p>Threads: vanilla offers and polls on its "Section Renderer" mailbox; the render thread may clear. Every queue
 * method is synchronized. The frame's camera and frustum are published by the render thread (immutable snapshot).
 */
public final class BuildOrder {
    /** Implemented on vanilla's compile task. */
    public interface Task {
        boolean antimatter$cancelled();

        double antimatter$dist0();

        /** The box of the section the task builds (null when unknown). */
        AABB antimatter$box();
    }

    private record View(Frustum frustum, Frustum soon, double x, double y, double z, long gen) {
    }

    /**
     * Where the view is about to be (OLED world, {@code terrain.oled}): out of view work inside it goes before other out
     * of view work. Null when the camera is not turning. Immutable; set by the render thread.
     */
    public static volatile Frustum soon;

    private static final long OUT_OF_VIEW = 1L << 61;
    private static final long SOON = 1L << 60;
    private static final long DIST_MAX = (1L << 60) - 1;
    private static final long REKEY_NS = 33_000_000L;

    private static volatile View view;
    private static long viewGen;
    /** The mailbox thread while it is inside vanilla's pollTask (only there may a queue defer to the other one). */
    static volatile Thread pollThread;

    // stats (racy counters, display only)
    public static long picks;
    public static long picksOutOfView;
    public static long merged;
    public static long yields;
    public static long rekeys;

    private BuildOrder() {
    }

    /** Render thread, once per frame before sections are scheduled: the camera and frustum the order follows. */
    public static void frame(Frustum frustum, double x, double y, double z) {
        if (!Feature.BUILD_ORDER.on()) {
            return;
        }
        try {
            view = new View(new Frustum(frustum), soon, x, y, z, ++viewGen);
        } catch (Throwable t) {
            Guard.fail(Feature.BUILD_ORDER, t);
        }
    }

    public static void pollStart() {
        pollThread = Thread.currentThread();
    }

    public static void pollEnd() {
        pollThread = null;
    }

    public static void reset() {
        picks = 0;
        picksOutOfView = 0;
        merged = 0;
        yields = 0;
        rekeys = 0;
        uploadReorders = 0;
        uploadOrderNs = 0;
    }

    public static String line() {
        if (!Feature.BUILD_ORDER.on()) {
            return "Build order: vanilla" + (Guard.failed(Feature.BUILD_ORDER) ? " (failed)" : "");
        }
        return String.format(java.util.Locale.ROOT, "Build order: %d builds (%d out of view), %d cancelled dropped, %d yields to view, %d re-sorts, %d upload drains reordered (%.3f ms each on the render thread)",
                picks, picksOutOfView, merged, yields, rekeys, uploadReorders, uploadReorders == 0 ? 0.0 : uploadOrderNs / 1e6 / uploadReorders);
    }

    /**
     * Render thread: the order in which deferred upload groups run (indices into {@code pending}): in view and
     * nearest first, ties in arrival order. Null when build order is off, no view is known, or there is nothing to
     * reorder (vanilla's arrival order then).
     */
    static int[] uploadOrder(java.util.List<UploadQueue.Group> pending) {
        int n = pending.size();
        View v = view;
        if (n < 2 || n >= (1 << 20) || v == null || !Feature.BUILD_ORDER.on()) {
            return null;
        }
        long t0 = System.nanoTime();
        try {
            // one primitive sort: view bit, distance (40 bits, whole blocks squared), arrival index (20 bits)
            long[] keys = new long[n];
            for (int i = 0; i < n; i++) {
                UploadQueue.Group g = pending.get(i);
                AABB bb = g.box;
                long k;
                if (g.done) {
                    k = (3L << 61) - (1L << 20);
                } else if (bb == null) {
                    k = 0; // unknown section: keeps its place ahead (vanilla order among themselves)
                } else {
                    double dx = bb.minX + 8 - v.x;
                    double dy = bb.minY + 8 - v.y;
                    double dz = bb.minZ + 8 - v.z;
                    long d = Math.min((long) (dx * dx + dy * dy + dz * dz), (1L << 40) - 1);
                    k = (v.frustum.isVisible(bb) ? 0 : 1L << 60) | d << 20;
                }
                keys[i] = k | i;
            }
            java.util.Arrays.sort(keys);
            int[] out = new int[n];
            for (int i = 0; i < n; i++) {
                out[i] = (int) (keys[i] & 0xFFFFF);
            }
            uploadReorders++;
            uploadOrderNs += System.nanoTime() - t0;
            return out;
        } catch (Throwable t) {
            Guard.fail(Feature.BUILD_ORDER, t);
            return null;
        }
    }

    public static long uploadReorders;
    public static long uploadOrderNs;

    // ------------------------------------------------------------------ shared heap

    private static final class Entry implements Comparable<Entry> {
        final Object task;
        final long seq;
        long key;
        /** View generation the key was computed with. */
        long gen = -1;

        Entry(Object task, long seq) {
            this.task = task;
            this.seq = seq;
        }

        @Override
        public int compareTo(Entry o) {
            int c = Long.compare(key, o.key);
            return c != 0 ? c : Long.compare(seq, o.seq);
        }
    }

    /** One queue's storage. {@code rebuilds}: vanilla sorted it by distance at creation, else arrival order. */
    private static final class Heap {
        final boolean rebuilds;
        PriorityQueue<Entry> pq = new PriorityQueue<>();
        long seq;
        long keyedGen = -1;
        boolean keyedOn;
        long keyedAt;
        long rekeyNs;
        Heap partner;

        Heap(boolean rebuilds) {
            this.rebuilds = rebuilds;
        }

        long key(Entry e, boolean on, View v) {
            if (!on) {
                return rebuilds ? Double.doubleToLongBits(Math.max(0, dist0(e.task))) : 0;
            }
            AABB bb = e.task instanceof Task t ? t.antimatter$box() : null;
            if (bb == null || v == null) {
                return Math.min((long) dist0(e.task), DIST_MAX);
            }
            double dx = bb.minX + 8 - v.x;
            double dy = bb.minY + 8 - v.y;
            double dz = bb.minZ + 8 - v.z;
            long d = Math.min((long) (dx * dx + dy * dy + dz * dz), DIST_MAX);
            if (v.frustum.isVisible(bb)) {
                return d;
            }
            // about to come into view (a turn): after what is in view, before the rest
            return v.soon != null && v.soon.isVisible(bb) ? SOON | d : OUT_OF_VIEW | d;
        }

        void add(Object task) {
            top(); // keys of waiting tasks follow a mode switch first, so old and new keys never mix
            Entry e = new Entry(task, seq++);
            boolean on = Feature.BUILD_ORDER.on();
            View v = on ? view : null;
            e.key = key(e, on, v);
            e.gen = v == null ? -1 : v.gen;
            pq.add(e);
        }

        /** Re-sort when the mode changed, or the view moved on (at most every 33 ms); drop cancelled tops. */
        Entry top() {
            boolean on = Feature.BUILD_ORDER.on();
            View v = on ? view : null;
            long now = System.nanoTime();
            // A full re-key costs about 0.5 us per waiting task (BuildOrderCostTest): at most every 33 ms, and never
            // more than a tenth of the mailbox thread's time, so huge queues (render distance 32) re-key less often.
            long gap = Math.max(REKEY_NS, 10 * rekeyNs);
            if (on != keyedOn || (on && v != null && v.gen != keyedGen && now - keyedAt >= gap)) {
                ArrayList<Entry> all = new ArrayList<>(pq.size());
                long g = v == null ? -1 : v.gen;
                for (Entry e : pq) {
                    if (cancelled(e.task)) {
                        merged++;
                        continue;
                    }
                    e.key = key(e, on, v);
                    e.gen = g;
                    all.add(e);
                }
                pq = new PriorityQueue<>(all);
                keyedOn = on;
                keyedGen = g;
                keyedAt = now;
                rekeyNs = System.nanoTime() - now;
                if (on) {
                    rekeys++;
                }
            }
            Entry e;
            for (int tries = 0; ; tries++) {
                e = pq.peek();
                if (e == null) {
                    return null;
                }
                if (cancelled(e.task)) {
                    pq.poll();
                    merged++;
                    continue;
                }
                if (v == null || e.gen == v.gen || tries >= 32) {
                    return e;
                }
                // Between full re-keys the top is re-keyed on its own: a task that got worse (now behind or farther)
                // goes back down; one that got better stays on top.
                long k = key(e, true, v);
                e.gen = v.gen;
                if (k > e.key) {
                    pq.poll();
                    e.key = k;
                    pq.add(e);
                } else {
                    e.key = k;
                    return e;
                }
            }
        }
    }

    private static boolean cancelled(Object task) {
        return task instanceof Task t && t.antimatter$cancelled();
    }

    private static double dist0(Object task) {
        return task instanceof Task t ? t.antimatter$dist0() : 0;
    }

    private static boolean inView(Entry e) {
        return e.key < OUT_OF_VIEW;
    }

    /**
     * Poll for one queue. Inside vanilla's pollTask, a queue whose best task is out of view returns nothing while the
     * other queue has one in view; vanilla's pollTask then takes the other queue's task.
     */
    private static Object poll(Object lock, Heap h) {
        synchronized (lock) {
            try {
                Entry top = h.top();
                if (top == null) {
                    return null;
                }
                if (Feature.BUILD_ORDER.on() && !inView(top) && h.partner != null && Thread.currentThread() == pollThread) {
                    Entry other;
                    synchronized (h.partner) {
                        other = h.partner.top();
                    }
                    if (other != null && inView(other)) {
                        yields++;
                        return null;
                    }
                }
                h.pq.poll();
                picks++;
                if (!inView(top) && Feature.BUILD_ORDER.on()) {
                    picksOutOfView++;
                }
                return top.task;
            } catch (Throwable t) {
                Guard.fail(Feature.BUILD_ORDER, t);
                Entry e = h.pq.poll();
                return e == null ? null : e.task;
            }
        }
    }

    private static Object peek(Object lock, Heap h) {
        synchronized (lock) {
            Entry e = h.top();
            return e == null ? null : e.task;
        }
    }

    // ------------------------------------------------------------------ the two queues

    private static High lastHigh;

    /** Stands in for vanilla's {@code toBatchHighPriority} (rebuilds of shown sections, edits, resorts). */
    public static final class High extends PriorityBlockingQueue<Object> {
        final Heap heap = new Heap(true);

        public High() {
            lastHigh = this;
        }

        @Override
        public boolean offer(Object o) {
            if (o == null) {
                throw new NullPointerException();
            }
            synchronized (heap) {
                heap.add(o);
            }
            return true;
        }

        @Override
        public boolean add(Object o) {
            return offer(o);
        }

        @Override
        public void put(Object o) {
            offer(o);
        }

        @Override
        public Object poll() {
            return BuildOrder.poll(heap, heap);
        }

        @Override
        public Object peek() {
            return BuildOrder.peek(heap, heap);
        }

        @Override
        public int size() {
            synchronized (heap) {
                return heap.pq.size();
            }
        }

        @Override
        public boolean isEmpty() {
            return size() == 0;
        }

        @Override
        public void clear() {
            synchronized (heap) {
                heap.pq.clear();
            }
        }

        @Override
        public Iterator<Object> iterator() {
            return Collections.emptyIterator();
        }

        @Override
        public Object[] toArray() {
            return new Object[0];
        }

        @Override
        public boolean contains(Object o) {
            return false;
        }

        @Override
        public boolean remove(Object o) {
            return false;
        }
    }

    /** Stands in for vanilla's {@code toBatchLowPriority} (first meshes of new terrain). */
    public static final class Low extends LinkedBlockingDeque<Object> {
        final Heap heap = new Heap(false);

        public Low() {
            High h = lastHigh;
            lastHigh = null;
            if (h != null) {
                heap.partner = h.heap;
                h.heap.partner = heap;
            }
        }

        @Override
        public boolean offer(Object o) {
            if (o == null) {
                throw new NullPointerException();
            }
            synchronized (heap) {
                heap.add(o);
            }
            return true;
        }

        @Override
        public boolean add(Object o) {
            return offer(o);
        }

        @Override
        public boolean offerLast(Object o) {
            return offer(o);
        }

        @Override
        public void addLast(Object o) {
            offer(o);
        }

        @Override
        public void put(Object o) {
            offer(o);
        }

        @Override
        public Object poll() {
            return BuildOrder.poll(heap, heap);
        }

        @Override
        public Object pollFirst() {
            return poll();
        }

        @Override
        public Object peek() {
            return BuildOrder.peek(heap, heap);
        }

        @Override
        public int size() {
            synchronized (heap) {
                return heap.pq.size();
            }
        }

        @Override
        public boolean isEmpty() {
            return size() == 0;
        }

        @Override
        public void clear() {
            synchronized (heap) {
                heap.pq.clear();
            }
        }

        @Override
        public Iterator<Object> iterator() {
            return Collections.emptyIterator();
        }

        @Override
        public Object[] toArray() {
            return new Object[0];
        }

        @Override
        public boolean contains(Object o) {
            return false;
        }

        @Override
        public boolean remove(Object o) {
            return false;
        }
    }
}
