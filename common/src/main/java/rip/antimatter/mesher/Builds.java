package rip.antimatter.mesher;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.terrain.Land;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.chunk.Chunk;

import java.util.ArrayDeque;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Only CubeMesh.build runs off the render thread. Slot ownership, publication, tile state,
 * texture coordinates, lighting and world reads stay on the client thread. */
public final class Builds {
    public interface Target { void am$install(CubeMesh mesh, boolean lit); }
    private static final class Job {
        final WorldRenderer owner;
        final CubeMesh mesh;
        final boolean lit;
        final Future<?> result;

        Job(WorldRenderer owner, CubeMesh mesh, boolean lit) {
            this.owner = owner;
            this.mesh = mesh;
            this.lit = lit;
            this.result = pool.submit(mesh::build);
        }
    }
    private static final ArrayDeque<Job> pending = new ArrayDeque<Job>();
    private static final ArrayDeque<CubeMesh> spare = new ArrayDeque<CubeMesh>();
    private static ThreadPoolExecutor pool;
    private static Job[] slots = new Job[0];
    private static CubeMesh reference;
    private static WorldRenderer verifying;
    private static long priorityRevision = -1;
    private static int priority;
    private static int capacity, first, every, budget, sequence;
    private static long checked, different, queued, published, stale, direct, delayed;

    private Builds() { }

    public static void reset(int count) {
        if (pool != null) pool.shutdownNow();
        pool = null;
        pending.clear();
        spare.clear();
        slots = new Job[count];
        reference = null;
        verifying = null;
        sequence = 0;
        if (count == 0) return;
        first = Config.number("mesher.verifyFirst");
        every = Config.number("mesher.verify");
        budget = Config.number("chunks.uploadKB") * 1024;
        int n = Config.number("builders");
        if (n == 0) n = Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors() - 2));
        if (Feature.LIMIT_WORKERS.on()) n = Math.min(n, rip.antimatter.frame.Workers.processors(Runtime.getRuntime().availableProcessors()));
        capacity = n * 2 + 1;
        if (Feature.BUILDERS.on() && Feature.MESHER.on()) {
            pool = new ThreadPoolExecutor(n, n, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(), task -> {
                Thread t = new Thread(task, "Antimatter terrain");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                rip.antimatter.frame.Workers.background(t);
                return t;
            });
            pool.allowCoreThreadTimeOut(true);
        }
    }

    public static void invalidate(WorldRenderer owner) {
        int slot = owner.chunkIndex;
        if (slot < 0 || slot >= slots.length) return;
        Job job = slots[slot];
        if (job != null && job.owner == owner) slots[slot] = null;
    }

    private static void release(CubeMesh mesh) {
        if (mesh.data.length <= 524288 && spare.size() < capacity) spare.addLast(mesh);
    }

    /** A true return means the original section build is no longer needed. */
    public static boolean offer(WorldRenderer w, EntityLivingBase viewer) {
        if (!w.needsUpdate) return false;
        invalidate(w);
        if (Land.waking || !Land.enabled() || !Feature.MESHER.on() || viewer == null || w.chunkIndex < 0
                || w.chunkIndex >= slots.length || !org.lwjgl.opengl.GLContext.getCapabilities().OpenGL15) return false;
        long revision = Config.revision();
        if (priorityRevision != revision) {
            priority = rip.antimatter.early.GameOptions.integer("prioritizeChunkUpdates", Feature.NEARBY.on() ? 0 : 2, 0, 2);
            priorityRevision = revision;
        }
        if (w.distanceToEntitySquared(viewer) <= (priority == 2 ? 768 : priority == 1 ? 272 : 100)) return false;
        CubeMesh mesh = spare.pollFirst();
        if (mesh == null) mesh = new CubeMesh();
        boolean wasLit = Chunk.isLit;
        boolean lit;
        try {
            Chunk.isLit = false;
            if (!Snapshot.capture(w, mesh)) {
                release(mesh);
                return false;
            }
            lit = Chunk.isLit;
        } catch (RuntimeException e) {
            Guard.fail(Feature.MESHER, "reading a client section", e);
            return false;
        } finally {
            Chunk.isLit = wasLit;
        }

        if (++sequence <= first || every != 0 && sequence % every == 0) {
            reference = mesh;
            verifying = w;
            return false;
        }
        if (pool != null && Feature.BUILDERS.on() && pending.size() < capacity) {
            Job job = new Job(w, mesh, lit);
            pending.addLast(job);
            slots[w.chunkIndex] = job;
            queued++;
        } else {
            try {
                mesh.build();
                ((Target)w).am$install(mesh, lit);
                direct++;
            } catch (RuntimeException e) {
                Guard.fail(Feature.MESHER, "building a client section", e);
                return false;
            } finally {
                release(mesh);
            }
        }
        return true;
    }

    /** Drain completed jobs before clipping. Do not reuse their arrays while a worker has them. */
    public static void publish() {
        int sent = 0;
        for (int n = pending.size(); n > 0; n--) {
            Job job = pending.removeFirst();
            WorldRenderer w = job.owner;
            if (!job.result.isDone()) {
                pending.addLast(job);
                continue;
            }
            int bytes = job.mesh.words * 4;
            if (Feature.UPLOADS.on() && sent > 0 && sent + bytes > rip.antimatter.frame.Governor.uploads(budget)) {
                pending.addFirst(job);
                delayed++;
                break;
            }
            if (slots[w.chunkIndex] != job || w.needsUpdate || w.worldObj == null) {
                if (slots[w.chunkIndex] == job) slots[w.chunkIndex] = null;
                stale++;
                release(job.mesh);
                continue;
            }
            slots[w.chunkIndex] = null;
            boolean ok = Feature.MESHER.on() && Land.enabled();
            if (ok) {
                try {
                    job.result.get();
                    ((Target)w).am$install(job.mesh, job.lit);
                    published++;
                    sent += bytes;
                } catch (Exception e) {
                    Guard.fail(Feature.MESHER, "finishing a client section", e);
                    ok = false;
                }
            }
            release(job.mesh);
            if (!ok) {
                w.markDirty();
                w.updateRenderer(Minecraft.getMinecraft().renderViewEntity);
            }
        }
    }

    /** A sampled section always keeps Minecraft's geometry, even on an exact match. */
    public static void verify(WorldRenderer w, int[] actual, int words) {
        if (w != verifying) return;
        CubeMesh mesh = reference;
        try {
            mesh.build();
            checked++;
            if (mesh.words != words) throw new IllegalStateException("Word count " + mesh.words + " != " + words);
            for (int i = 0; i < words; i++) if (actual[i] != mesh.data[i])
                throw new IllegalStateException("Vertex " + i / 7 + " field " + i % 7 + " at " + w.posX + "," + w.posY + "," + w.posZ
                        + " expected " + Integer.toHexString(actual[i]) + " got " + Integer.toHexString(mesh.data[i]));
        } catch (RuntimeException e) {
            different++;
            Guard.fail(Feature.MESHER, "comparing section geometry", e);
        } finally {
            end(w);
        }
    }

    public static void end(WorldRenderer w) {
        if (w == verifying) {
            release(reference);
            reference = null;
            verifying = null;
        }
    }

    public static boolean pending(WorldRenderer w) {
        int i = w.chunkIndex;
        return i >= 0 && i < slots.length && slots[i] != null && slots[i].owner == w;
    }

    public static int outstanding() { return pending.size(); }

    public static String stats() {
        return checked + " checked, " + different + " different, " + queued + " queued, " + published
                + " published, " + stale + " stale, " + direct + " immediate, " + delayed + " deferred, "
                + pending.size() + " pending";
    }
}
