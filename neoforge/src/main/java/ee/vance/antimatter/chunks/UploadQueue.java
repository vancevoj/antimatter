package ee.vance.antimatter.chunks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Drop-in replacement for {@code SectionRenderDispatcher.toUpload}. Vanilla adds one runnable per mesh layer; this
 * queue groups the runnables of one compile task (one section) so a section is only ever uploaded whole, never
 * half old and half new across two frames.
 *
 * <p>Vanilla's own use ({@code add}, {@code poll}, {@code size}, {@code isEmpty}) keeps vanilla meaning: polling
 * drains everything in arrival order. {@link #drain} is the budgeted path.
 *
 * <p>Ordering rule: groups run in arrival order, except that an urgent group (a player's edit, a synchronous
 * rebuild) may run ahead of older groups that touch none of its vertex buffers. So every buffer sees its uploads in
 * exactly vanilla's order.
 *
 * <p>Threads: workers add (inside a compile task, tagged through a thread local); only the render thread polls.
 */
public final class UploadQueue extends ConcurrentLinkedQueue<Runnable> {
    public static final class Group {
        final ArrayList<Runnable> items = new ArrayList<>(4);
        final ArrayList<Object> buffers = new ArrayList<>(4);
        final boolean urgent;
        /** The section's box when build order knows it (null otherwise): in view and nearest uploads go first. */
        net.minecraft.world.phys.AABB box;
        UploadQueue owner;
        long readyAt;
        int next;
        boolean done;

        Group(boolean urgent) {
            this.urgent = urgent;
        }

        /** Unknown buffer set: must keep its place relative to everything. */
        boolean barrier() {
            return buffers.isEmpty();
        }

        boolean shares(Group o) {
            if (barrier() || o.barrier()) {
                return true;
            }
            for (Object a : buffers) {
                for (Object b : o.buffers) {
                    if (a == b) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static final ThreadLocal<Group> OPEN = new ThreadLocal<>();

    private final ConcurrentLinkedQueue<Group> incoming = new ConcurrentLinkedQueue<>();
    private final ArrayList<Group> pending = new ArrayList<>();
    private final AtomicInteger count = new AtomicInteger();

    /** Synchronous rebuilds (render thread) and player edits must show up the same frame, like vanilla. */
    public static boolean urgent(Object task) {
        return com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread() || (task instanceof UploadTag tag && tag.antimatter$player());
    }

    /** Start of a compile task on this thread. Returns null when one is already open (nested call). */
    public static Group open(boolean urgent) {
        return open(urgent, null);
    }

    /** As {@link #open(boolean)}, for a compile task that knows its section (build order). */
    public static Group open(boolean urgent, Object task) {
        if (OPEN.get() != null) {
            return null;
        }
        Group g = new Group(urgent);
        if (task instanceof BuildOrder.Task t) {
            g.box = t.antimatter$box();
        }
        OPEN.set(g);
        return g;
    }

    /** End of the compile task: the group becomes visible to the render thread as one unit. */
    public static void close(Group g) {
        if (g == null) {
            return;
        }
        OPEN.remove();
        if (g.owner != null && !g.items.isEmpty()) {
            g.owner.incoming.add(g);
        }
    }

    /** The task is about to upload into this vertex buffer. */
    public static void noteBuffer(Object buffer) {
        Group g = OPEN.get();
        if (g != null && !g.buffers.contains(buffer)) {
            g.buffers.add(buffer);
        }
    }

    @Override
    public boolean add(Runnable r) {
        return offer(r);
    }

    @Override
    public boolean offer(Runnable r) {
        if (r == null) {
            throw new NullPointerException();
        }
        count.incrementAndGet();
        Group g = OPEN.get();
        if (g != null && (g.owner == null || g.owner == this)) {
            g.owner = this;
            g.items.add(r);
            return true;
        }
        // Not from a tagged compile task: its own urgent barrier group, runs next frame at the latest like vanilla.
        Group s = new Group(true);
        s.owner = this;
        s.items.add(r);
        incoming.add(s);
        return true;
    }

    @Override
    public boolean isEmpty() {
        return count.get() == 0;
    }

    @Override
    public int size() {
        return count.get();
    }

    /** Items live in groups that only the render thread may touch; to anyone else the queue looks empty. */
    @Override
    public Runnable peek() {
        return null;
    }

    @Override
    public Iterator<Runnable> iterator() {
        return Collections.emptyIterator();
    }

    private int absorb(long now) {
        int n = 0;
        Group g;
        while ((g = incoming.poll()) != null) {
            g.readyAt = now;
            pending.add(g);
            n++;
        }
        return n;
    }

    /** Vanilla semantics: next runnable in arrival order (render thread). */
    @Override
    public Runnable poll() {
        absorb(System.nanoTime());
        while (!pending.isEmpty()) {
            Group g = pending.get(0);
            if (!g.done && g.next < g.items.size()) {
                Runnable r = g.items.get(g.next++);
                count.decrementAndGet();
                if (g.next >= g.items.size()) {
                    g.done = true;
                }
                return r;
            }
            pending.remove(0);
        }
        return null;
    }

    private static void run(Group g) {
        if (g.done) {
            return;
        }
        g.done = true;
        while (g.next < g.items.size()) {
            Runnable r = g.items.get(g.next++);
            g.owner.count.decrementAndGet();
            r.run();
        }
    }

    /** Runs group {@code i} after every older pending group it shares a buffer with (recursively). */
    private void runChain(int i) {
        Group g = pending.get(i);
        if (g.done) {
            return;
        }
        for (int j = 0; j < i; j++) {
            Group e = pending.get(j);
            if (!e.done && e.shares(g)) {
                runChain(j);
            }
        }
        run(g);
    }

    /** Runs {@code g} after every older pending group on any of its buffers (recursively). Lists are in arrival order. */
    private static void runAfterOlder(Group g, java.util.IdentityHashMap<Object, ArrayList<Group>> byBuffer) {
        if (g.done) {
            return;
        }
        for (Object b : g.buffers) {
            ArrayList<Group> list = byBuffer.get(b);
            if (list == null) {
                continue;
            }
            for (Group e : list) {
                if (e == g) {
                    break;
                }
                if (!e.done) {
                    runAfterOlder(e, byBuffer);
                }
            }
        }
        run(g);
    }

    /** Result of one budgeted drain. */
    public record Drain(int arrived, int urgentRun, int deferredRun, int left, long urgentNs, long deferredNs) {
    }

    /**
     * The budgeted drain. Urgent groups always run (with whatever must precede them). Other groups run in arrival
     * order while {@code allowanceNs} lasts, at least one per frame, and any group older than {@code maxAgeNs}.
     */
    public Drain drain(long allowanceNs, long maxAgeNs, double avgGroupNs) {
        long t0 = System.nanoTime();
        int arrived = absorb(t0);
        int urgentRun = 0;
        for (int i = 0; i < pending.size(); i++) {
            Group g = pending.get(i);
            if (g.urgent && !g.done) {
                runChain(i);
                urgentRun++;
            }
        }
        long t1 = System.nanoTime();
        int deferredRun = 0;
        int[] order = BuildOrder.uploadOrder(pending);
        java.util.IdentityHashMap<Object, ArrayList<Group>> byBuffer = null;
        if (order != null) {
            // older groups per vertex buffer, so a group that runs ahead finds what must precede it without a scan
            byBuffer = new java.util.IdentityHashMap<>();
            for (Group g : pending) {
                if (g.done) {
                    continue;
                }
                if (g.barrier()) {
                    byBuffer = null;
                    order = null; // a group with unknown buffers: arrival order for this drain
                    break;
                }
                for (Object b : g.buffers) {
                    byBuffer.computeIfAbsent(b, k -> new ArrayList<>(2)).add(g);
                }
            }
        }
        for (int k = 0; k < pending.size(); k++) {
            int i = order == null ? k : order[k];
            Group g = pending.get(i);
            if (g.done) {
                continue;
            }
            long now = System.nanoTime();
            long used = now - t1;
            boolean old = now - g.readyAt > maxAgeNs;
            // Stop before a group that would overrun the allowance, unless nothing ran yet (progress) or it is old.
            // With an order (build order on) the loop goes on past it, so old groups further back still run.
            if (deferredRun > 0 && !old && used + avgGroupNs * 0.5 > allowanceNs) {
                if (order == null) {
                    break;
                }
                continue;
            }
            if (order == null) {
                run(g);
            } else {
                runAfterOlder(g, byBuffer); // older groups sharing a buffer first: every buffer keeps vanilla's upload order
            }
            deferredRun++;
        }
        long t2 = System.nanoTime();
        pending.removeIf(x -> x.done);
        return new Drain(arrived, urgentRun, deferredRun, pendingGroups(), t1 - t0, t2 - t1);
    }

    /** Groups waiting on the render thread side (render thread only). */
    public int pendingGroups() {
        if (pending.isEmpty() && incoming.isEmpty()) {
            return 0; // the usual frame: nothing to upload, no iterator, no queue walk
        }
        int n = 0;
        for (int i = 0, size = pending.size(); i < size; i++) {
            if (!pending.get(i).done) {
                n++;
            }
        }
        return n + incoming.size();
    }
}
