package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import org.lwjgl.system.MemoryUtil;

/**
 * Upload staging without render thread copies (GL 4.4 persistent mapping, or ARB_buffer_storage).
 *
 * <p>One buffer is mapped once, persistently and coherently, for writing. The worker thread that built a mesh copies
 * its prepared vertices straight into a free range of it; the render thread then only records a GPU copy
 * ({@code glCopyBufferSubData}) into the region buffer. Vanilla's path and {@code glBufferSubData} both copy the
 * mesh on the render thread (into the driver's own staging) and can wait for the GPU when the target buffer is busy.
 *
 * <p>Ranges come back after the GPU has done the copies that used them. A worker
 * that finds no room simply leaves the mesh to the normal upload. A mesh that is never uploaded (cancelled task)
 * returns its range when it is closed.
 */
final class Staging {
    private static final int SIZE = 32 << 20;
    private static final int ALIGN = 64;
    private static volatile boolean ready;
    /** Workers inside put() (the mapping must not go away under them). */
    private static final java.util.concurrent.atomic.AtomicInteger WRITERS = new java.util.concurrent.atomic.AtomicInteger();
    private static int buffer;
    private static long base;
    // An offset is meaningful only in its own mapping. A cancelled job may close after a store restart.
    private static Object owner;
    // first-fit free list, guarded by LOCK (workers allocate, the render thread frees)
    private static final Object LOCK = new Object();
    private static int[] fs = new int[64];
    private static int[] fl = new int[64];
    private static int nf;
    private static final UploadCompletion COPIES = new UploadCompletion(new UploadCompletion.Driver() {
        public long fence() { return TerrainGl.frameFence(); }
        public boolean done(long fence) { return TerrainGl.fenceDone(fence); }
        public void delete(long fence) { TerrainGl.fenceDelete(fence); }
        public void release(int offset, int bytes) { free(offset, bytes); }
    });
    static long bytesStaged;
    static long fullMisses;
    // render thread writes into the store (terrain.stagedUploads)
    /** GL 3.2 path: one buffer object that gets a fresh store per upload (orphaning), then a GPU copy. */
    private static int stream;
    static long ringWrites;
    static long streamWrites;
    static long directWrites;
    /** Render thread time in the GL calls of each path (0 ring, 1 stream, 2 direct, 3 GPU copies of worker staged meshes). */
    static final long[] PATH_NS = new long[4];
    static final long[] PATH_BYTES = new long[4];
    static final long[] PATH_WORST_NS = new long[4];

    private static void time(int path, long t0, long bytes) {
        long ns = System.nanoTime() - t0;
        PATH_NS[path] += ns;
        PATH_BYTES[path] += bytes;
        if (ns > PATH_WORST_NS[path]) {
            PATH_WORST_NS[path] = ns;
        }
    }

    private Staging() {
    }

    /** Render thread, at store start: create and map the ring when the driver can. */
    static void init() {
        if (ready) {
            return;
        }
        try {
            if (!TerrainGl.bufferStorage()) {
                return;
            }
            buffer = TerrainGl.bufCreate();
            base = TerrainGl.bufMapPersistent(buffer, SIZE);
            if (base == 0) {
                TerrainGl.bufDelete(buffer);
                buffer = 0;
                return;
            }
            synchronized (LOCK) {
                owner = new Object();
                fs[0] = 0;
                fl[0] = SIZE;
                nf = 1;
            }
            ready = true;
            Log.info("Terrain: upload staging on (" + (SIZE >> 20) + " MB persistent mapping, workers write meshes directly)");
        } catch (Throwable t) {
            Log.warn("Terrain: upload staging unavailable: " + t);
            ready = false;
        }
    }

    /** Workers may stage meshes into the ring (part of terrain.regions). */
    static boolean workerStaging() {
        return ready;
    }

    /**
     * Render thread: writes {@code bytes} from {@code from} into an arena at {@code unitStart} without ever writing
     * into a buffer the GPU may still read. Region buffers are drawn every frame, so a {@code glBufferSubData} into
     * them can make the driver wait for the GPU (or copy the whole buffer aside), depending on the driver. Instead
     * the bytes go into memory the GPU is not using and a GPU copy moves them, ordered after the draws in flight:
     * <ul>
     *   <li>GL 4.4: a free range of the persistent ring (the same ring workers fill), freed after the frame's fence.</li>
     *   <li>GL 3.2 to 4.3, or the ring is full: a fresh store of one stream buffer per upload ({@code glBufferData}
     *       with the data, which orphans the previous store; the driver keeps it until its copy ran).</li>
     * </ul>
     * Same bytes in the same place as a direct write, so exact. Off or failed: the direct write.
     */
    static void write(Arena a, int unitStart, long from, long bytes) {
        write(a.id, (long) unitStart * a.unit, from, bytes);
    }

    /** {@link #write(Arena, int, long, long)} into any store buffer (the pack stream of an arena too) at byte {@code dst}. */
    static void write(int target, long dst, long from, long bytes) {
        long t0 = System.nanoTime();
        if (Feature.TERRAIN_STAGED.on() && bytes > 0) {
            try {
                if (ready && bytes <= Integer.MAX_VALUE) {
                    int at = reserveAndCopy(from, (int) bytes, null);
                    if (at >= 0) {
                        TerrainGl.bufCopy(buffer, at, target, dst, bytes);
                        COPIES.add(at, (int) ((bytes + ALIGN - 1) & -ALIGN));
                        bytesStaged += bytes;
                        ringWrites++;
                        time(0, t0, bytes);
                        return;
                    }
                }
                if (stream == 0) {
                    stream = TerrainGl.bufCreate();
                }
                TerrainGl.bufData(stream, bytes, from, TerrainGl.STREAM);
                TerrainGl.bufCopy(stream, 0, target, dst, bytes);
                streamWrites++;
                time(1, t0, bytes);
                return;
            } catch (Throwable t) {
                Guard.fail(Feature.TERRAIN_STAGED, t);
            }
        }
        TerrainGl.bufSub(target, dst, bytes, from);
        directWrites++;
        time(2, t0, bytes);
    }

    static String line() {
        StringBuilder t = new StringBuilder();
        String[] names = {"ring", "stream", "direct", "worker-staged copy"};
        for (int i = 0; i < 4; i++) {
            if (PATH_BYTES[i] > 0) {
                t.append(String.format(java.util.Locale.ROOT, "; %s %.2f ms per MB (%.1f MB, worst call %.2f ms)", names[i],
                        PATH_NS[i] / 1e6 / (PATH_BYTES[i] / 1048576.0), PATH_BYTES[i] / 1048576.0, PATH_WORST_NS[i] / 1e6));
            }
        }
        return String.format(java.util.Locale.ROOT, "Upload path: %s; render thread writes %d ring, %d stream, %d direct; worker staged %.1f MB, ring full %d times%s",
                (ready ? "workers stage into the ring, " : "") + (!Feature.TERRAIN_STAGED.on() ? "render thread writes direct (stagedUploads off)"
                        : ready ? "render thread writes ring + stream" : "render thread writes stream (GL 3.2 orphaning)"),
                ringWrites, streamWrites, directWrites, bytesStaged / 1048576.0, fullMisses, t) + ", upload fences: " + COPIES.shared + " shared, " + COPIES.dedicated + " dedicated";
    }

    /** Worker: copies {@code bytes} from {@code from} into a free range. Returns the offset, or -1 when full. */
    static int put(long from, int bytes, MeshPrep.Info info) {
        if (!ready || bytes <= 0) {
            return -1;
        }
        WRITERS.incrementAndGet();
        try {
            if (!ready) {
                return -1;
            }
            return reserveAndCopy(from, bytes, info);
        } finally {
            WRITERS.decrementAndGet();
        }
    }

    private static int reserveAndCopy(long from, int bytes, MeshPrep.Info info) {
        int need = (bytes + ALIGN - 1) & -ALIGN;
        int at = -1;
        synchronized (LOCK) {
            for (int i = 0; i < nf; i++) {
                if (fl[i] >= need) {
                    if (info != null) info.stagingOwner = owner;
                    at = fs[i];
                    fs[i] += need;
                    fl[i] -= need;
                    if (fl[i] == 0) {
                        System.arraycopy(fs, i + 1, fs, i, nf - i - 1);
                        System.arraycopy(fl, i + 1, fl, i, nf - i - 1);
                        nf--;
                    }
                    break;
                }
            }
        }
        if (at < 0) {
            fullMisses++;
            return -1;
        }
        if (info != null && info.compactOnCopy) {
            info.encode(from, base + at, bytes / info.stride(), info.slot);
        } else {
            MemoryUtil.memCopy(from, base + at, bytes);
        }
        return at;
    }

    /** Render thread: GPU copy from the ring into an arena; the range is freed after this frame's fence. */
    static void copyTo(int offset, int bytes, Arena arena, int unitStart) {
        long t0 = System.nanoTime();
        TerrainGl.bufCopy(buffer, offset, arena.id, (long) unitStart * arena.unit, bytes);
        arena.written(unitStart, bytes);
        time(3, t0, bytes);
        COPIES.add(offset, (bytes + ALIGN - 1) & -ALIGN);
        bytesStaged += bytes;
    }

    /** Checked on the render thread, which alone creates and deletes the mapping. */
    static boolean current(MeshPrep.Info info) {
        return ready && info.stagingOwner == owner;
    }

    /** Never free a range into the next mapping, even if GL recycled its numeric buffer name. */
    static void drop(int offset, MeshPrep.Info info) {
        synchronized (LOCK) {
            if (offset >= 0 && current(info)) free(offset, (info.stagedBytes + ALIGN - 1) & -ALIGN);
        }
    }

    static long coveredByDraw() {
        return COPIES.submitted();
    }

    static void drawFinished(long end) {
        COPIES.signalled(end);
    }

    static void frame() {
        if (ready) COPIES.frame();
    }

    private static void free(int start, int n) {
        synchronized (LOCK) {
            int i = 0;
            while (i < nf && fs[i] < start) {
                i++;
            }
            boolean joinPrev = i > 0 && fs[i - 1] + fl[i - 1] == start;
            boolean joinNext = i < nf && start + n == fs[i];
            if (joinPrev && joinNext) {
                fl[i - 1] += n + fl[i];
                System.arraycopy(fs, i + 1, fs, i, nf - i - 1);
                System.arraycopy(fl, i + 1, fl, i, nf - i - 1);
                nf--;
            } else if (joinPrev) {
                fl[i - 1] += n;
            } else if (joinNext) {
                fs[i] = start;
                fl[i] += n;
            } else {
                if (nf == fs.length) {
                    fs = java.util.Arrays.copyOf(fs, nf * 2);
                    fl = java.util.Arrays.copyOf(fl, nf * 2);
                }
                System.arraycopy(fs, i, fs, i + 1, nf - i);
                System.arraycopy(fl, i, fl, i + 1, nf - i);
                fs[i] = start;
                fl[i] = n;
                nf++;
            }
        }
    }

    /** Render thread: unmap and delete (store restart). Waits for copies still in flight. */
    static void delete() {
        if (stream != 0) {
            TerrainGl.bufDelete(stream);
            stream = 0;
        }
        if (!ready) {
            return;
        }
        ready = false;
        while (WRITERS.get() > 0) {
            Thread.onSpinWait();
        }
        TerrainGl.finish();
        COPIES.reset();
        TerrainGl.bufUnmap(buffer);
        TerrainGl.bufDelete(buffer);
        buffer = 0;
        base = 0;
    }
}
