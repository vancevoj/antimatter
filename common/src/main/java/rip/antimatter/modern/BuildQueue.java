package rip.antimatter.modern;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection.SectionTask;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Sections waiting to be built, nearest to the camera first. The game looks at every waiting task under one lock each
 * time a thread wants the next one; with thousands waiting the threads mostly wait for each other. Here both kinds
 * (first builds and rebuilds) lie in arrays sorted from far to near, with a short unsorted end for what just came in.
 * The choice between the two kinds is the game's: a nearer rebuild goes first, but after two of them a first build does.
 */
public final class BuildQueue {
    /** The camera may move this far (in blocks, squared) before distances are worked out again. */
    private static final double MOVED = 8 * 8;
    private static final int TAIL = 48;

    private static final class Lane {
        SectionTask[] task = new SectionTask[256], other = new SectionTask[256];
        float[] key = new float[256], otherKey = new float[256];
        int sorted, size;
        /** How many went since somebody asked: taken, or cancelled and dropped. */
        private int went;
        double x, y, z;

        void add(SectionTask t) {
            if (size == task.length) {
                task = java.util.Arrays.copyOf(task, size * 2);
                key = java.util.Arrays.copyOf(key, size * 2);
            }
            key[size] = Float.NaN;
            task[size++] = t;
        }

        private static float far(SectionTask t, double x, double y, double z) {
            var p = t.getRenderOrigin();
            double dx = p.getX() + 0.5 - x, dy = p.getY() + 0.5 - y, dz = p.getZ() + 0.5 - z;
            return (float) (dx * dx + dy * dy + dz * dz);
        }

        private void sort(double cx, double cy, double cz) {
            x = cx;
            y = cy;
            z = cz;
            int n = 0;
            for (int i = 0; i < size; i++) {
                SectionTask t = task[i];
                if (t.isCancelled.get()) continue;
                key[n] = far(t, cx, cy, cz);
                task[n++] = t;
            }
            java.util.Arrays.fill(task, n, size, null);
            went += size - n;
            size = sorted = n;
            if (other.length < task.length) {
                other = new SectionTask[task.length];
                otherKey = new float[task.length];
            }
            // merge sort from far to near; of equal ones the older stays nearer to the end and so goes first
            SectionTask[] a = task, b = other;
            float[] ka = key, kb = otherKey;
            for (int i = 0, j = n - 1; i < j; i++, j--) { // the oldest last
                SectionTask t = a[i];
                a[i] = a[j];
                a[j] = t;
                float k = ka[i];
                ka[i] = ka[j];
                ka[j] = k;
            }
            for (int w = 1; w < n; w *= 2) {
                for (int from = 0; from < n; from += 2 * w) {
                    int mid = Math.min(from + w, n), to = Math.min(from + 2 * w, n), l = from, r = mid;
                    for (int o = from; o < to; o++) {
                        boolean left = r >= to || l < mid && ka[l] >= ka[r];
                        int s = left ? l++ : r++;
                        b[o] = a[s];
                        kb[o] = ka[s];
                    }
                }
                SectionTask[] t = a;
                a = b;
                b = t;
                float[] k = ka;
                ka = kb;
                kb = k;
            }
            task = a;
            other = b;
            key = ka;
            otherKey = kb;
            java.util.Arrays.fill(other, null);
            java.util.Arrays.fill(task, n, task.length, null);
        }

        /** The place of the nearest task, or -1. */
        int best(double cx, double cy, double cz) {
            if (size == 0) return -1;
            double dx = cx - x, dy = cy - y, dz = cz - z;
            if (size - sorted > TAIL || sorted > 1 && dx * dx + dy * dy + dz * dz > MOVED) sort(cx, cy, cz);
            while (size > 0 && size <= sorted && task[size - 1].isCancelled.get()) {
                task[--size] = null;
                sorted = size;
                went++;
            }
            int best = -1;
            float near = Float.MAX_VALUE;
            for (int i = sorted - 1; i >= 0; i--) {
                if (task[i].isCancelled.get()) continue;
                best = i;
                near = far(task[i], cx, cy, cz);
                break;
            }
            for (int i = sorted; i < size; i++) {
                if (task[i].isCancelled.get()) continue;
                float d = far(task[i], cx, cy, cz);
                if (d < near) {
                    near = d;
                    best = i;
                }
            }
            distance = near;
            if (best < 0 && size > 0) { // all of them cancelled
                java.util.Arrays.fill(task, 0, size, null);
                went += size;
                size = sorted = 0;
            }
            return best;
        }

        float distance;

        SectionTask take(int i) {
            SectionTask t = task[i];
            if (i < sorted) { // the last living one of the sorted part: behind it only cancelled ones
                int gone = sorted - i, rest = size - sorted;
                System.arraycopy(task, sorted, task, i, rest);
                java.util.Arrays.fill(task, size - gone, size, null);
                sorted = i;
                size -= gone;
                went += gone;
            } else {
                task[i] = task[--size];
                task[size] = null;
                went++;
            }
            return t;
        }

        void clear() {
            for (int i = 0; i < size; i++) {
                task[i].cancel();
                task[i] = null;
            }
            went += size;
            size = sorted = 0;
        }

        int left() {
            int n = went;
            went = 0;
            return n;
        }
    }

    /** Stands in the line of newcomers for: everything before me is no longer wanted. */
    private static final Object CLEAR = new Object();
    /** Who adds never waits: a builder that is put to sleep while it holds the lock would stop the picture. */
    private final ConcurrentLinkedQueue<Object> incoming = new ConcurrentLinkedQueue<>();
    private final Semaphore work = new Semaphore(0);
    private final AtomicInteger size = new AtomicInteger();
    private final ReentrantLock lock = new ReentrantLock();
    private final Lane first = new Lane(), again = new Lane();
    private int quota = 2;

    public void add(SectionTask t) {
        size.incrementAndGet();
        incoming.add(t);
        work.release();
    }

    /** The best task, or null: nothing is left, or what was left is cancelled. */
    public SectionTask poll(Vec3 camera) {
        lock.lock();
        try {
            for (Object o; (o = incoming.poll()) != null; ) {
                if (o == CLEAR) {
                    first.clear();
                    again.clear();
                } else {
                    SectionTask t = (SectionTask) o;
                    (t.isRecompile() ? again : first).add(t);
                }
            }
            int a = again.best(camera.x, camera.y, camera.z), f = first.best(camera.x, camera.y, camera.z);
            SectionTask t;
            if (a < 0 || f >= 0 && (quota <= 0 || !(again.distance < first.distance))) {
                quota = 2;
                t = f < 0 ? null : first.take(f);
            } else {
                quota--;
                t = again.take(a);
            }
            size.addAndGet(-first.left() - again.left());
            return t;
        } finally {
            lock.unlock();
        }
    }

    /** Waits for something to do. Every task that comes in wakes one thread. */
    boolean await(long millis) throws InterruptedException {
        return work.tryAcquire(millis, TimeUnit.MILLISECONDS);
    }

    /** Another queue is served from now on: whoever waits here looks up. */
    void wake(int threads) {
        work.release(threads);
    }

    public int size() {
        return size.get();
    }

    public void clear() {
        incoming.add(CLEAR);
        work.release();
    }
}
