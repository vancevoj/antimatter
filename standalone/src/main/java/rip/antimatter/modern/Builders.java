package rip.antimatter.modern;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Log;
import net.minecraft.CrashReport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection.SectionTask;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection.SectionTask.SectionTaskResult;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Threads that only build sections. The game gives this work to the pool that also makes and lights the land of a
 * single player world, one pool task per section, behind everything that waits there already.
 */
public final class Builders {
    private static final int THREADS = many(Runtime.getRuntime().availableProcessors());
    private static volatile SectionRenderDispatcher served;
    private static volatile BuildQueue queue;
    private static boolean started;
    private static final AtomicLong done = new AtomicLong();

    private Builders() {
    }

    /** The render thread and the server of a single player world keep a core each. */
    static int many(int cores) {
        return cores <= 2 ? 1 : cores <= 4 ? 2 : cores <= 8 ? cores - 3 : Math.min(16, cores * 2 / 3);
    }

    private static boolean lean;

    /** How many buffers the game's own pool gets; once it has only one, the game's way of building is no longer taken in this session. */
    public static int packs(int threads) {
        lean = Feature.BUILD_QUEUE.on();
        return lean ? 1 : threads;
    }

    public static boolean on() {
        return lean || Feature.BUILD_QUEUE.on();
    }

    /** From now on the threads build for this dispatcher. */
    public static void serve(SectionRenderDispatcher d, BuildQueue q) {
        if (queue == q && served == d) return;
        BuildQueue old = queue;
        served = d;
        queue = q;
        if (old != null) old.wake(THREADS);
        synchronized (Builders.class) {
            if (started) return;
            started = true;
            for (int i = 1; i <= THREADS; i++) {
                Thread t = new Thread(Builders::loop, "Antimatter builder " + i);
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                t.start();
            }
        }
    }

    /** The world is gone: nothing here holds on to it. */
    public static void leave(SectionRenderDispatcher d) {
        Regions.frame();
        if (served != d) return;
        BuildQueue old = queue;
        served = null;
        queue = null;
        if (old != null) old.wake(THREADS);
    }

    private static void loop() {
        rip.antimatter.machine.ThreadHygiene.lower();
        SectionBufferBuilderPack buffers = null;
        while (true) {
            try {
                BuildQueue q = queue;
                SectionRenderDispatcher d = served;
                if (q == null || d == null) {
                    Thread.sleep(20);
                    continue;
                }
                if (!q.await(1000)) continue;
                SectionTask t = q.poll(d.cameraPosition.get());
                if (t == null) continue;
                if (t.isCancelled.get() || t.isCompleted.get() || d.closed) {
                    continue;
                }
                if (buffers == null) buffers = new SectionBufferBuilderPack();
                boolean whole = false;
                try {
                    SectionTaskResult result = t.doTask(buffers);
                    t.isCompleted.set(true);
                    if (result == SectionTaskResult.SUCCESSFUL) {
                        buffers.clearAll();
                        whole = true;
                    }
                } finally {
                    if (!whole) buffers.discardAll();
                }
                done.incrementAndGet();
            } catch (InterruptedException e) {
                return;
            } catch (Throwable e) {
                Log.error("A section could not be built", e);
                Minecraft.getInstance().delayCrash(CrashReport.forThrowable(e, "Batching sections"));
            }
        }
    }
}
