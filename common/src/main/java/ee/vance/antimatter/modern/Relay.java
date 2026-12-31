package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import ee.vance.antimatter.platform.Others;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What the {@link Crowd} may not take, because other mods have a hand in it, is read and noted down by the game as always.
 * When that is done, the game poses every noted model and works out its corners, one after the other. That second half is
 * nothing but the game's own arithmetic, so it goes to the crowd's cores ({@code render.relay}): each has copies of the
 * models ({@link Twin}) and writes a stretch of the list. The game then goes through its list in its own order and finds
 * the corners ready: the same bytes in the same places.
 */
public final class Relay {
    private static final int FEWEST = 16, GROUP = 4;

    /** The vertices one core wrote in one format. */
    private static final class Sheet {
        final ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 14);
        BufferBuilder open;
    }

    static final class Worker {
        /** The thread that draws uses the game's own models. */
        final boolean game;
        final PoseStack poses = new PoseStack();
        final Map<VertexFormat, Sheet> sheets = new IdentityHashMap<>();
        final Map<Model<?>, Twin> twins = new IdentityHashMap<>();
        int generation = -1;

        Worker(boolean game) {
            this.game = game;
        }

        Sheet sheet(VertexFormat format) {
            Sheet s = sheets.get(format);
            if (s == null) sheets.put(format, s = new Sheet());
            if (s.open == null) s.open = new BufferBuilder(s.bytes, PrimitiveTopology.QUADS, format);
            return s;
        }

        void clear() {
            for (Sheet s : sheets.values()) {
                if (s.open == null) continue;
                s.open.elementsToFill = 0;
                var mesh = s.open.build();
                if (mesh != null) mesh.close();
                s.open = null;
            }
        }
    }

    static final class Round {
        final AtomicInteger next = new AtomicInteger();
        final Crowd.Count finished = new Crowd.Count();
        final int count;

        Round(int count) {
            this.count = count;
        }

        int left() {
            return count - next.get();
        }
    }

    static volatile Round round;
    private static Round active;
    private static final Worker OWN = new Worker(true);
    private static ModelFeatureRenderer.Submit<?>[] jobs = new ModelFeatureRenderer.Submit<?>[256];
    private static Sheet[] sheets = new Sheet[256];
    private static int[] from = new int[256], to = new int[256];
    /** Which parts of the game's model are shown right now: nothing but a pose changes that, but somebody may have. */
    private static long[] shown = new long[256], skipped = new long[256];
    private static int count, at;
    private static volatile int generation;
    /** Models without a copy. */
    private static final Set<Model<?>> UNFIT = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger back = new AtomicInteger(), broken = new AtomicInteger();
    private static volatile String who;
    private static Boolean free;

    private static long frames, given, waitNs, bytes;

    private Relay() {
    }

    /** New models: the copies are out of date. */
    static void reloaded() {
        generation++;
        UNFIT.clear();
    }

    private static boolean free() {
        if (free == null) {
            String r = "net.minecraft.client.renderer.", p = null;
            if (Company.GUESTS) {
                p = Others.patches(r + "feature.ModelFeatureRenderer", false, "prepareModel", "buildGroup");
                if (p == null) p = Others.patches(r + "feature.RenderTypeFeatureRenderer", false, "getVertexBuilder");
                if (p == null) p = Others.patches(r + "StagedVertexBuffer", false, "getVertexBuilder");
            }
            free = p == null;
            if (p != null) Guard.disable(Feature.RELAY, p + " changes how models are written");
        }
        return free;
    }

    /** Everything of this frame is noted down and sorted, nothing is written yet (the thread that draws). */
    public static void begin(List<SubmitNode> all) {
        end();
        if (!Feature.RELAY.on() || !free()) return;
        int n = 0;
        Model<?> last = null;
        for (int i = 0, size = all.size(); i < size; i++) {
            if (!(all.get(i) instanceof ModelFeatureRenderer.Submit<?> s)) continue;
            Model<?> m = s.model();
            if (s.sheetedDecalPose() != null || s.renderType().primitiveTopology() != PrimitiveTopology.QUADS || !Company.known(m.getClass()) || !UNFIT.isEmpty() && UNFIT.contains(m)
                    || Company.GUESTS && (s.state() instanceof EntityRenderState e && Others.marked(e) || s.uvMapping() != null && !Company.known(s.uvMapping().getClass()))) continue;
            if (n == jobs.length) grow();
            if (m == last) {
                shown[n] = shown[n - 1];
                skipped[n] = skipped[n - 1];
            } else {
                List<ModelPart> parts = m.allParts();
                if (parts.size() > 64) continue;
                long a = 0, b = 0;
                for (int k = 0, c = parts.size(); k < c; k++) {
                    ModelPart p = parts.get(k);
                    if (p.visible) a |= 1L << k;
                    if (p.skipDraw) b |= 1L << k;
                }
                shown[n] = a;
                skipped[n] = b;
                last = m;
            }
            jobs[n++] = s;
        }
        if (n < FEWEST) {
            Arrays.fill(jobs, 0, n, null);
            return;
        }
        count = n;
        at = 0;
        Crowd.hire();
        round = active = new Round(n);
        Crowd.wake();
        frames++;
    }

    private static void grow() {
        int n = jobs.length * 2;
        jobs = Arrays.copyOf(jobs, n);
        sheets = Arrays.copyOf(sheets, n);
        from = Arrays.copyOf(from, n);
        to = Arrays.copyOf(to, n);
        shown = Arrays.copyOf(shown, n);
        skipped = Arrays.copyOf(skipped, n);
    }

    /** Any core. */
    static void work(Round r, Worker w) {
        for (int i; (i = r.next.getAndAdd(GROUP)) < r.count; ) {
            int end = Math.min(i + GROUP, r.count);
            try {
                if (w.generation != generation) {
                    w.generation = generation;
                    w.twins.clear();
                }
                for (int k = i; k < end; k++) one(k, w);
            } finally {
                r.finished.through(end - i);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <S> void one(int k, Worker w) {
        ModelFeatureRenderer.Submit<S> s = (ModelFeatureRenderer.Submit<S>) jobs[k];
        Model<? super S> m = s.model();
        Sheet sheet = null;
        try {
            if (!w.game) {
                Twin t = w.twins.get(m);
                if (t == null) w.twins.put(m, t = Twin.of(m));
                long a = shown[k], b = skipped[k];
                List<ModelPart> parts = t.parts;
                for (int i = 0, n = parts.size(); i < n; i++) {
                    ModelPart p = parts.get(i);
                    p.visible = (a >>> i & 1) != 0;
                    p.skipDraw = (b >>> i & 1) != 0;
                }
                m = (Model<? super S>) t.model;
            }
            sheet = w.sheet(s.renderType().format());
            from[k] = vertices(sheet);
            write(s, m, w.poses, sheet.open);
            to[k] = vertices(sheet);
            sheets[k] = sheet;
        } catch (Throwable t) {
            sheets[k] = null; // the game does this one itself
            if (sheet != null && sheet.open != null) sheet.open.elementsToFill = 0;
            while (!w.poses.isEmpty()) w.poses.popPose();
            Company.HandBack h = Company.handedBack(t);
            if (h != null) {
                who = h.why;
                back.incrementAndGet();
            } else {
                UNFIT.add(s.model());
                if (broken.incrementAndGet() <= 5) Log.warn("Relay: the game writes " + s.model().getClass().getName() + " itself: " + t);
            }
        }
    }

    /** ModelFeatureRenderer.prepareModel. */
    private static <S> void write(ModelFeatureRenderer.Submit<S> s, Model<? super S> model, PoseStack poses, BufferBuilder to) {
        poses.last().set(s.pose());
        VertexConsumer out = s.uvMapping() == null ? to : s.uvMapping().wrap(to);
        model.antimatter$posed = null;
        model.setupAnim(s.state());
        model.renderToBuffer(poses, out, s.lightCoords(), s.overlayCoords(), s.tintedColor());
    }

    private static int vertices(Sheet s) {
        return ((BufferBuilderModelAccess) (Object) s.open).antimatter$mVertices();
    }

    /** The game wants to write this model: it is written already (true), or it has to do it itself. */
    public static boolean give(ModelFeatureRenderer.Submit<?> s, ModelFeatureRenderer game) {
        Round r = active;
        if (r == null || at >= count || jobs[at] != s) return false;
        if (r.finished.get() < r.count) {
            work(r, OWN);
            if (r.finished.get() < r.count) {
                long t = System.nanoTime();
                Crowd.done(r.finished, r.count);
                waitNs += System.nanoTime() - t;
            }
        }
        int k = at++, n = to[k] - from[k];
        Sheet sheet = sheets[k];
        if (sheet == null) return false;
        BufferBuilder into = (BufferBuilder) game.getVertexBuilder(s.renderType());
        given++;
        if (n == 0) return true;
        int size = s.renderType().format().getVertexSize();
        long source = sheet.bytes.pointer + (long) from[k] * size;
        BufferBuilderModelAccess b = (BufferBuilderModelAccess) (Object) into;
        long p = b.antimatter$mBuffer().reserve(n * size);
        MemoryUtil.memCopy(source, p, (long) n * size);
        b.antimatter$mSetVertices(b.antimatter$mVertices() + n);
        b.antimatter$mSetVertexPointer(p + (long) (n - 1) * size);
        bytes += (long) n * size;
        return true;
    }

    /** Everything was written, or the frame ended in some other way. */
    public static void end() {
        Round r = active;
        if (r == null) return;
        active = null;
        int next = r.next.getAndSet(Integer.MAX_VALUE / 2);
        Crowd.done(r.finished, Math.min((next + GROUP - 1) / GROUP * GROUP, r.count)); // nobody may still write
        OWN.clear();
        Crowd.relayed();
        Arrays.fill(jobs, 0, count, null);
        Arrays.fill(sheets, 0, count, null);
        count = 0;
        int b = back.get();
        if (b > 200 && b > given / 4 && Feature.RELAY.on()) Guard.disable(Feature.RELAY, Company.owner(who) + " patches models");
    }

    public static String stats() {
        double f = Math.max(1, frames);
        return String.format(Locale.ROOT, "Relay: %d frames, %.0f models each written by several cores, %.0f KB, waited %.3f ms, %d given back, %d models without a copy",
                frames, given / f, bytes / 1024.0 / f, waitNs / 1e6 / f, back.get(), UNFIT.size());
    }
}
