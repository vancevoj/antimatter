package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.TlsfAllocator;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.util.Util;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkBufferCopy;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * The way of a finished section to the graphics card ({@code terrain.uploads}). The game copies every section twice, once
 * under a lock that all builders and the render thread share and once more on the render thread, and waits in a loop
 * when its one buffer is full. Here a builder takes a place in the land's memory and writes there itself:
 * <ul>
 * <li>DIRECT: the memory of the graphics card can be written by the processor (built-in graphics, and cards with
 * resizable BAR). Nothing is copied any more, the render thread only learns that a section is ready.</li>
 * <li>STAGED: builders write into memory the card can read, and the render thread notes down one copy command for all
 * sections of a frame.</li>
 * <li>PLAIN: neither is there (old OpenGL): ordinary memory, handed to the driver by the render thread.</li>
 * </ul>
 * Places that are given up wait until the frames that may still draw them are done.
 */
public final class Uploads {
    public enum Way { DIRECT, STAGED, PLAIN }

    /** Groups of memory: one for each layer; the sorted lists of water and glass lie next to their faces. */
    private static final int LAYERS = ChunkSectionLayer.values().length, WET = ChunkSectionLayer.TRANSLUCENT.ordinal(), ORDER = LAYERS;
    private static final int HEAP = 64 << 20, SEGMENT = 8 << 20, SEGMENTS = 8, SLACK = HEAP / 4;
    /** At most this long per frame, unless the sections come from the player's own changes. */
    private static final long BUDGET = 2000L * 1000;

    /** The one of the running world, or null: the game uploads itself. */
    public static volatile Uploads now;

    /** What the Vulkan command encoder does for us (mixin/vulkan). */
    public interface Encoder {
        /** Copies were recorded: whatever comes next has to wait for them. */
        void antimatter$copied();
    }

    /** Whose section it is (mixin/land). */
    public interface Section {
        SectionRenderDispatcher antimatter$dispatcher();
    }

    /** A stretch of the land's memory. Write to {@link #address} only forwards and never read there: it is not cached. */
    public static final class Place {
        private static final int WRITING = 0, WRITTEN = 1, SHOWN = 2, GONE = 3;
        public final int bytes;
        /** Where the bytes go. */
        public final long address;
        private final Uploads owner;
        private final Heap heap;
        private final TlsfAllocator.Allocation spot;
        private final Segment from;
        private final int fromAt;
        private int state;
        /** A section mesh holds it and gives it back; otherwise the MeshData does when it is closed. */
        public boolean taken;

        private Place(Uploads owner, int bytes, Heap heap, TlsfAllocator.Allocation spot, Segment from, int fromAt) {
            this.owner = owner;
            this.bytes = bytes;
            this.heap = heap;
            this.spot = spot;
            this.from = from;
            this.fromAt = fromAt;
            this.address = from != null ? from.address + fromAt : heap.address + spot.getOffsetFromHeap();
        }

        /** All bytes are there. */
        public void written() {
            if (state != WRITING) return;
            state = WRITTEN;
            owner.writing.decrementAndGet();
        }

        /** Not needed after all. Also after {@link #written}, as long as no section shows it. */
        public void cancel() {
            if (state == WRITING) owner.writing.decrementAndGet();
            else if (state != WRITTEN) return;
            state = GONE;
            if (from != null) from.open.decrementAndGet();
            heap.group.back(this);
        }
    }

    private static final class Heap {
        final Group group;
        final GpuBuffer buffer;
        final GpuBufferSlice.MappedView view;
        final long address;
        final TlsfAllocator room;
        int places;

        Heap(Group group, Made m) {
            this.group = group;
            buffer = m.buffer;
            view = m.view;
            address = view == null ? 0 : MemoryUtil.memAddress(view.data());
            room = new TlsfAllocator(new TlsfAllocator.Heap(m.buffer.size()));
        }
    }

    private record Made(GpuBuffer buffer, GpuBufferSlice.MappedView view) {
        void close() {
            if (view != null) view.close();
            buffer.close();
        }
    }

    private final class Group {
        final List<Heap> heaps = new ArrayList<>();
        long used;

        /** A place of this size, or null: no memory left, more is on its way. Heap and spot only, see {@link #reserve}. */
        synchronized TlsfAllocator.Allocation take(int bytes, Heap[] where) {
            for (int tries = 0; ; tries++) {
                for (int i = 0, n = heaps.size(); i < n; i++) {
                    Heap h = heaps.get(i);
                    TlsfAllocator.Allocation a = h.room.allocate(bytes, 16);
                    if (a == null) continue;
                    h.places++;
                    used += a.getSize();
                    where[0] = h;
                    if ((long) heaps.size() * heapSize - used < SLACK) wantSpare();
                    return a;
                }
                Made m = tries > 0 ? null : more();
                if (m == null) return null;
                heaps.add(new Heap(this, m));
            }
        }

        synchronized void back(Place p) {
            used -= p.spot.getSize();
            p.heap.places--;
            p.heap.room.free(p.spot);
        }

        /** One that holds nothing any more, if there is another. */
        synchronized Heap empty() {
            if (heaps.size() > 1) for (int i = heaps.size() - 1; i >= 0; i--) if (heaps.get(i).places == 0) return heaps.remove(i);
            return null;
        }
    }

    /** Memory the card can read, filled from front to back by all builders at once. */
    private static final class Segment {
        final GpuBuffer buffer;
        final GpuBufferSlice.MappedView view;
        final long address;
        final int size;
        final boolean once;
        final AtomicInteger next = new AtomicInteger();
        /** Places in it that were not copied yet. */
        final AtomicInteger open = new AtomicInteger();
        GpuFence fence;

        Segment(Made m, int size, boolean once) {
            buffer = m == null ? null : m.buffer;
            view = m == null ? null : m.view;
            address = view != null ? MemoryUtil.memAddress(view.data()) : MemoryUtil.nmemAllocChecked(size);
            this.size = size;
            this.once = once;
        }

        void close() {
            if (fence != null) fence.close();
            if (buffer == null) MemoryUtil.nmemFree(address);
            else {
                view.close();
                buffer.close();
            }
        }
    }

    /** A section whose layers are all written, or (order) the new order of its water. */
    private record Ready(RenderSection section, CompiledSectionMesh mesh, Place order) {
    }

    private record Leaving(GpuFence fence, long step, List<Place> places) {
    }

    private final SectionRenderDispatcher dispatcher;
    private final GpuDevice device;
    public final Way way;
    /** Buffers may be made on any thread (Vulkan). */
    private final boolean anywhere;
    private final int heapSize;
    private final Group[] groups = new Group[LAYERS];
    private final ConcurrentLinkedQueue<Ready> ready = new ConcurrentLinkedQueue<>(), own = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Place> given = new ConcurrentLinkedQueue<>();
    private List<Place> leavingNext = new ArrayList<>();
    private final ArrayDeque<Leaving> leaving = new ArrayDeque<>();
    private final AtomicInteger writing = new AtomicInteger();
    private volatile boolean closed;
    private final Thread render = Thread.currentThread();
    private long step;

    // spare heap
    /** Made for nothing: kept as the spare one or closed by the render thread. */
    private final ConcurrentLinkedQueue<Made> extra = new ConcurrentLinkedQueue<>();
    private Made spare;
    private boolean spareComing;

    // STAGED and PLAIN
    private volatile Segment segment;
    private final ArrayDeque<Segment> freeSegments = new ArrayDeque<>();
    private final List<Segment> fullSegments = new ArrayList<>();
    private int segments;
    private boolean wantSegment;

    private Uploads(SectionRenderDispatcher dispatcher, GpuDevice device) {
        this.dispatcher = dispatcher;
        this.device = device;
        var info = device.getDeviceInfo();
        long most = (long) info.limits().maxTexelBufferElements() * BindGroupLayouts.TERRAIN_VERTEX_TEXEL_FORMAT.blockSize();
        heapSize = (int) Math.min(Integer.toUnsignedLong((int) Math.min(most, Integer.MAX_VALUE)), HEAP) & -32;
        VulkanCommandEncoder vulkan = vulkan();
        anywhere = vulkan != null;
        Way w = vulkan != null && vulkan.transientMemory.useDeviceMemoryForMappedGpuStaging ? Way.DIRECT : info.features().persistentMapping() ? Way.STAGED : Way.PLAIN;
        way = w;
        for (int i = 0; i < LAYERS; i++) groups[i] = new Group();
        if (anywhere) Util.backgroundExecutor().execute(() -> first());
        else first();
        if (way != Way.DIRECT) for (int i = 0; i < 2; i++) freeSegments.add(newSegment());
        Log.info("Land uploads: " + way + ", " + (heapSize >> 20) + " MB a piece");
    }

    private VulkanCommandEncoder vulkan() {
        return device.createCommandEncoder() instanceof FrontendCommandEncoder f && f.backend() instanceof VulkanCommandEncoder e ? e : null;
    }

    /** A dispatcher starts. Render thread. */
    public static Uploads open(SectionRenderDispatcher d, GpuDevice device) {
        return now = new Uploads(d, device);
    }

    // ------------------------------------------------------------------------------------------------ memory

    /** One piece for each layer, before the first section is done. */
    private void first() {
        writing.incrementAndGet(); // the world is not closed meanwhile
        try {
            for (Group g : groups) {
                if (closed) return;
                Made m = make();
                synchronized (g) {
                    if (g.heaps.isEmpty()) {
                        g.heaps.add(new Heap(g, m));
                        continue;
                    }
                }
                extra.add(m);
            }
        } catch (Throwable t) {
            failed(t);
        } finally {
            writing.decrementAndGet();
        }
    }

    private Made make() {
        long t = System.nanoTime();
        int usage = Direct.use(GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC);
        if (way == Way.DIRECT) usage |= GpuBuffer.USAGE_MAP_WRITE;
        GpuBuffer b = device.createBuffer(() -> "Antimatter land", usage, heapSize);
        Made m = new Made(b, way == Way.DIRECT ? b.map(false, true) : null);
        t = System.nanoTime() - t;
        made.incrementAndGet();
        if (Thread.currentThread() == render) madeHere.addAndGet(t);
        return m;
    }

    private Segment newSegment() {
        segments++;
        if (way == Way.PLAIN) return new Segment(null, SEGMENT, false);
        GpuBuffer b = device.createBuffer(() -> "Antimatter land on its way", GpuBuffer.USAGE_MAP_WRITE | GpuBuffer.USAGE_COPY_SRC | GpuBuffer.USAGE_HINT_CLIENT_STORAGE, SEGMENT);
        return new Segment(new Made(b, b.map(false, true)), SEGMENT, false);
    }

    private synchronized Made more() {
        if (spare != null) {
            Made m = spare;
            spare = null;
            return m;
        }
        if (anywhere || Thread.currentThread() == render) return make();
        spareComing = true;
        return null;
    }

    private synchronized void wantSpare() {
        if (spare != null || spareComing || closed) return;
        spareComing = true;
        if (anywhere) Util.backgroundExecutor().execute(() -> {
            writing.incrementAndGet(); // the world is not closed meanwhile
            try {
                if (closed) return;
                Made m = make();
                synchronized (this) {
                    spareComing = false;
                    if (spare == null) {
                        spare = m;
                        return;
                    }
                }
                extra.add(m);
            } catch (Throwable t) {
                Log.error("No memory for more land ahead of time", t); // tried again when a section really needs it
            } finally {
                writing.decrementAndGet();
            }
        });
    }

    /** A place for a layer's faces. Null: none now, try again soon or use the ordinary way (a MeshData with bytes). */
    public Place faces(ChunkSectionLayer layer, int bytes) {
        return reserve(layer.ordinal(), bytes);
    }

    /** A place for a sorted list. */
    public Place order(int bytes) {
        return reserve(WET, bytes);
    }

    private Place reserve(int group, int bytes) {
        if (bytes <= 0 || bytes > heapSize) throw new IllegalArgumentException("A section layer of " + bytes + " bytes");
        writing.incrementAndGet();
        Place p = null;
        try {
            if (!closed) p = take(groups[group], bytes);
        } finally {
            if (p == null) writing.decrementAndGet();
        }
        return p;
    }

    private Place take(Group g, int bytes) {
        Heap[] where = new Heap[1];
        TlsfAllocator.Allocation spot = g.take(bytes, where);
        if (spot == null) return null;
        if (way == Way.DIRECT) return new Place(this, bytes, where[0], spot, null, 0);
        int need = bytes + 15 & -16;
        while (true) {
            Segment s = segment;
            if (s != null && need <= SEGMENT) {
                s.open.incrementAndGet();
                int at = s.next.getAndAdd(need);
                if (at >= 0 && at + need <= s.size) return new Place(this, bytes, where[0], spot, s, at);
                s.open.decrementAndGet();
            }
            synchronized (fullSegments) {
                if (need > SEGMENT || segments >= SEGMENTS && freeSegments.isEmpty() && Thread.currentThread() == render) {
                    Segment one = new Segment(null, need, true); // larger than all of them, or the render thread, which cannot wait for itself
                    one.open.incrementAndGet();
                    fullSegments.add(one);
                    return new Place(this, bytes, where[0], spot, one, 0);
                }
                if (segment == s) {
                    if (s != null) fullSegments.add(s);
                    segment = freeSegments.poll();
                    if (segment == null && segments < SEGMENTS) {
                        if (anywhere || way == Way.PLAIN || Thread.currentThread() == render) segment = newSegment();
                        else wantSegment = true;
                    }
                    if (segment == null) {
                        g.back(new Place(this, bytes, where[0], spot, null, 0));
                        return null;
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ builders

    /** Finished bytes of one layer (or, without faces, a new order). False: no room now, ask again. */
    public boolean add(RenderSection section, ChunkSectionLayer layer, CompiledSectionMesh mesh, ByteBuffer faces, ByteBuffer order) {
        if (closed) { // built for a world that was left; its places may already be in the memory of the next one
            release(mesh);
            return true;
        }
        long t = System.nanoTime(), c = clock();
        boolean mine = Thread.currentThread() == render;
        try {
            Place[] places = mesh.antimatter$places;
            int l = layer.ordinal();
            if (faces == null && places[l] != null && places[l].state == Place.SHOWN || faces == null && order != null && mesh.antimatter$left == 0) {
                Place p = copy(WET, order);
                if (p == null) return wait(t, mine);
                (mine ? own : ready).add(new Ready(section, mesh, p));
                return true;
            }
            if (places[l] == null) {
                if (faces == null) return true; // closed meanwhile
                if ((places[l] = copy(l, faces)) == null) return wait(t, mine);
            }
            if (order != null && places[ORDER] == null && (places[ORDER] = copy(WET, order)) == null) return wait(t, mine);
            if (--mesh.antimatter$left == 0) (mine ? own : ready).add(new Ready(section, mesh, null));
            return true;
        } finally {
            t = clock() - c;
            (mine ? addHere : addTime).addAndGet(t);
        }
    }

    private Place copy(int group, ByteBuffer data) {
        Place p = reserve(group, data.remaining());
        if (p == null) return null;
        MemoryUtil.memCopy(MemoryUtil.memAddress(data), p.address, p.bytes);
        p.written();
        bytes.addAndGet(p.bytes);
        return p;
    }

    private boolean wait(long since, boolean mine) {
        if (mine) {
            drain(true);
            return false;
        }
        waits.incrementAndGet();
        LockSupport.parkNanos(200_000);
        waited.addAndGet(System.nanoTime() - since);
        return false;
    }

    /** A result for this section, begun at that time, may be shown. False: a newer one is there already, or the section moved on. Holds the section's lock. */
    public static boolean emptied(RenderSection s, long started) {
        if (started < s.antimatter$since || started < s.antimatter$newest) return false;
        s.antimatter$newest = started;
        return true;
    }

    /** A mesh that is not shown any more, or never was. Any thread. */
    public void release(SectionMesh mesh) {
        if (!(mesh instanceof CompiledSectionMesh m) || m.antimatter$places == null) return;
        synchronized (m) {
            for (Place p : m.antimatter$places) {
                if (p == null) continue;
                if (p.state == Place.SHOWN) leave(p);
                else p.cancel();
            }
        }
    }

    private void leave(Place p) {
        p.state = Place.GONE;
        given.add(p);
    }

    public SectionRenderDispatcher.RenderSectionBufferSlice slice(SectionMesh mesh, ChunkSectionLayer layer) {
        if (!(mesh instanceof CompiledSectionMesh m) || m.antimatter$places == null) return null;
        Place p = m.antimatter$places[layer.ordinal()], o = layer.ordinal() == WET ? m.antimatter$places[ORDER] : null;
        if (p == null || p.state != Place.SHOWN) return null;
        return new SectionRenderDispatcher.RenderSectionBufferSlice(p.heap.buffer, p.spot.getOffsetFromHeap(), o == null ? null : o.heap.buffer, o == null ? 0 : o.spot.getOffsetFromHeap());
    }

    // ------------------------------------------------------------------------------------------------ render thread

    /** Once a frame, after the land was drawn. */
    public void drain(boolean all) {
        long t = System.nanoTime(), c = clock();
        step++;
        int n = 0;
        for (Ready r; (r = own.poll()) != null; n++) show(r);
        for (Ready r; (r = ready.poll()) != null; ) {
            show(r);
            if ((++n & 7) == 0 && !all && System.nanoTime() - t > BUDGET) break;
        }
        if (way != Way.DIRECT) {
            copies.flush();
            turnOver();
        }
        letGo();
        t = clock() - c;
        if (n > 0) {
            busy++;
            shown += n;
            drainTime += t;
        }
        if (t > drainMost) drainMost = t;
        steps++;
    }

    private void show(Ready r) {
        RenderSection s = r.section;
        CompiledSectionMesh m = r.mesh;
        if (r.order != null) {
            synchronized (m) {
                Place old = m.antimatter$places[ORDER];
                if (s.getSectionMesh() != m || old == null || old.state != Place.SHOWN) {
                    r.order.cancel();
                    return;
                }
                put(r.order);
                m.antimatter$places[ORDER] = r.order;
                leave(old);
            }
            SectionDraws.touch(s);
            return;
        }
        SectionMesh old;
        synchronized (s) {
            if (!emptied(s, m.getCompileTaskStartTime())) {
                dropped++;
                release(m);
                return;
            }
            for (Place p : m.antimatter$places) if (p != null) put(p);
            old = s.setSectionMesh(m);
        }
        old.close();
        release(old);
    }

    private void put(Place p) {
        p.state = Place.SHOWN;
        if (p.from != null) copies.add(p);
    }

    /** Places nobody draws any more are free once the frames under way are done: one step for lists that still hold them, then a fence. */
    private void letGo() {
        while (!leaving.isEmpty() && (leaving.peek().step + 2 < step) && leaving.peek().fence.awaitCompletion(0)) {
            Leaving l = leaving.poll();
            l.fence.close();
            if (l.places.size() < 64) free(l.places);
            else Util.backgroundExecutor().execute(() -> { // a whole view was given up
                writing.incrementAndGet();
                try {
                    if (!closed) free(l.places);
                } finally {
                    writing.decrementAndGet();
                }
            });
        }
        if (!leavingNext.isEmpty()) {
            leaving.add(new Leaving(device.createCommandEncoder().createFence(), step, leavingNext));
            leavingNext = new ArrayList<>();
        }
        for (Place p; (p = given.poll()) != null; ) leavingNext.add(p);
        for (Made m; (m = extra.poll()) != null; ) keep(m);
        if ((step & 63) == 0) {
            for (Group g : groups) {
                Heap h = g.empty();
                if (h != null) keep(new Made(h.buffer, h.view));
            }
        }
        if (!anywhere) {
            boolean make;
            synchronized (this) {
                make = spareComing && spare == null;
                spareComing = false;
            }
            if (make) {
                Made m = make();
                synchronized (this) {
                    spare = m;
                }
            }
            synchronized (fullSegments) {
                if (wantSegment && segments < SEGMENTS) freeSegments.add(newSegment());
                wantSegment = false;
            }
        }
    }

    private static void free(List<Place> places) {
        for (Place p : places) p.heap.group.back(p);
    }

    private void keep(Made m) {
        synchronized (this) {
            if (spare == null) {
                spare = m;
                return;
            }
        }
        m.close();
    }

    /** Segments that are full and copied go back to the builders when the card has read them. */
    private void turnOver() {
        synchronized (fullSegments) {
            for (int i = fullSegments.size() - 1; i >= 0; i--) {
                Segment s = fullSegments.get(i);
                if (s.open.get() != 0) continue;
                if (s.buffer != null && s.fence == null) {
                    s.fence = device.createCommandEncoder().createFence();
                    continue;
                }
                if (s.fence != null) {
                    if (!s.fence.awaitCompletion(0)) continue;
                    s.fence.close();
                    s.fence = null;
                }
                fullSegments.remove(i);
                if (s.once) s.close();
                else {
                    s.next.set(0);
                    freeSegments.add(s);
                }
            }
        }
    }

    /** The copies of one frame: one command for each pair of buffers. */
    private final class Copies {
        private Segment[] from = new Segment[16];
        private Heap[] to = new Heap[16];
        private long[][] regions = new long[16][];
        private int[] count = new int[16], held = new int[16];
        private int pairs;

        void add(Place p) {
            int i = 0;
            while (i < pairs && (from[i] != p.from || to[i] != p.heap)) i++;
            if (i == pairs) {
                if (pairs == from.length) {
                    from = Arrays.copyOf(from, pairs * 2);
                    to = Arrays.copyOf(to, pairs * 2);
                    regions = Arrays.copyOf(regions, pairs * 2);
                    count = Arrays.copyOf(count, pairs * 2);
                    held = Arrays.copyOf(held, pairs * 2);
                }
                pairs++;
                from[i] = p.from;
                to[i] = p.heap;
                count[i] = held[i] = 0;
                if (regions[i] == null) regions[i] = new long[3 * 64];
            }
            held[i]++;
            long[] r = regions[i];
            int n = count[i] * 3;
            long target = p.spot.getOffsetFromHeap();
            if (n > 0 && r[n - 3] + r[n - 1] == p.fromAt && r[n - 2] + r[n - 1] == target) {
                r[n - 1] += p.bytes;
                return;
            }
            if (n == r.length) r = regions[i] = Arrays.copyOf(r, n * 2);
            r[n] = p.fromAt;
            r[n + 1] = target;
            r[n + 2] = p.bytes;
            count[i]++;
        }

        void flush() {
            if (pairs == 0) return;
            CommandEncoder encoder = device.createCommandEncoder();
            VulkanCommandEncoder vulkan = vulkan();
            for (int i = 0; i < pairs; i++) {
                Segment s = from[i];
                long[] r = regions[i];
                int n = count[i];
                if (s.buffer == null) {
                    for (int k = 0; k < n * 3; k += 3) encoder.writeToBuffer(to[i].buffer.slice(r[k + 1], r[k + 2]), MemoryUtil.memByteBuffer(s.address + r[k], (int) r[k + 2]));
                } else if (vulkan != null) {
                    try (VkBufferCopy.Buffer c = VkBufferCopy.malloc(n)) {
                        long at = c.address();
                        for (int k = 0; k < n * 3; k++) MemoryUtil.memPutLong(at + k * 8L, r[k]);
                        VK12.vkCmdCopyBuffer(((Occlusion.Encoder) vulkan).antimatter$commands(), ((VulkanGpuBuffer) s.buffer).vkBuffer(), ((VulkanGpuBuffer) to[i].buffer).vkBuffer(), c);
                    }
                } else {
                    for (int k = 0; k < n * 3; k += 3) encoder.copyToBuffer(s.buffer.slice(r[k], r[k + 2]), to[i].buffer.slice(r[k + 1], r[k + 2]));
                }
                commands++;
                regionsAll += n;
            }
            if (vulkan != null) ((Encoder) vulkan).antimatter$copied();
            for (int i = 0; i < pairs; i++) {
                from[i].open.addAndGet(-held[i]);
                from[i] = null;
                to[i] = null;
            }
            pairs = 0;
        }
    }

    private final Copies copies = new Copies();

    /** Something went wrong: the land is built again, and the game takes it from there on its own way. */
    public static void failed(Throwable t) {
        if (Guard.failed(Feature.TERRAIN_UPLOADS)) return;
        Guard.fail(Feature.TERRAIN_UPLOADS, t);
        Minecraft mc = Minecraft.getInstance();
        mc.schedule(() -> {
            if (mc.level == null) return;
            mc.levelExtractor.allChanged();
            mc.levelExtractor.shouldResetLevelRenderData = true;
        });
    }

    /** The world is left. Render thread. */
    public void close() {
        if (closed) return;
        closed = true;
        if (now == this) now = null;
        long t = System.nanoTime();
        while (writing.get() != 0) {
            if (System.nanoTime() - t > 3_000_000_000L) { // rather lose the memory than let a builder write into nothing
                Log.warn("Land uploads: a builder is still writing, its memory stays");
                return;
            }
            LockSupport.parkNanos(50_000);
        }
        ready.clear();
        own.clear();
        for (Leaving l : leaving) l.fence.close();
        leaving.clear();
        for (Group g : groups) for (Heap h : g.heaps) new Made(h.buffer, h.view).close();
        if (spare != null) spare.close();
        for (Made m : extra) m.close();
        if (segment != null) segment.close();
        for (Segment s : freeSegments) s.close();
        for (Segment s : fullSegments) s.close();
    }

    // ------------------------------------------------------------------------------------------------ numbers

    
    public static long clock() {
        return System.nanoTime();
    }

    static final AtomicLong addTime = new AtomicLong(), addHere = new AtomicLong(), waits = new AtomicLong(), waited = new AtomicLong(), bytes = new AtomicLong(), made = new AtomicLong(), madeHere = new AtomicLong();
    static long steps, busy, shown, dropped, drainTime, drainMost, commands, regionsAll;
    private static long gameFrom;

    /** For comparison: the same two places of the game's own way. */
    public static void gameDrain(boolean begin) {
        if (begin) {
            gameFrom = clock();
            return;
        }
        long t = clock() - gameFrom;
        steps++;
        if (t > 20_000) {
            busy++;
            drainTime += t;
        }
        if (t > drainMost) drainMost = t;
    }

    public static void gameAdd(long t, int size) {
        addTime.addAndGet(t);
        bytes.addAndGet(size);
        shown++;
    }

    public static void reset() {
        addTime.set(0);
        addHere.set(0);
        waits.set(0);
        waited.set(0);
        bytes.set(0);
        steps = busy = shown = dropped = drainTime = drainMost = commands = regionsAll = 0;
    }

    public static String stats() {
        Uploads u = now;
        int heaps = 0;
        long used = 0;
        if (u != null) for (Group g : u.groups) {
            heaps += g.heaps.size();
            used += g.used;
        }
        return String.format(Locale.ROOT, "Land uploads: %s, %d sections, %.1f MB; render thread %.1f us per frame with some (%d of %d), longest %.2f ms, own changes %.1f ms; builders %.1f us each, waited %d times, %.1f ms; %d heaps, %.1f MB used, %d made, %.1f ms of it on the render thread; %d copy commands with %d parts; %d late results dropped",
                u == null ? "the game's" : u.way, shown, bytes.get() / 1e6, drainTime / 1e3 / Math.max(1, busy), busy, steps, drainMost / 1e6, addHere.get() / 1e6, addTime.get() / 1e3 / Math.max(1, shown), waits.get(), waited.get() / 1e6, heaps, used / 1e6, made.get(), madeHere.get() / 1e6, commands, regionsAll, dropped);
    }
}
