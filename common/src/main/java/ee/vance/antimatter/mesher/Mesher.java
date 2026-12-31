package ee.vance.antimatter.mesher;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.modern.MeshCheck;
import ee.vance.antimatter.modern.SectionDraws;
import ee.vance.antimatter.platform.Seam;
import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;

import java.util.Locale;
import java.util.function.Supplier;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * terrain.mesher: sections are built by {@link Build}, which writes what the game's compiler would write. A few sections
 * are built both ways and compared byte for byte while playing; one difference and the game builds everything again.
 */
public final class Mesher {
    /** Where it is proven (Seam.OWN_SECTIONS). */
    public static final boolean OWN = Seam.OWN_SECTIONS;
    /** 0 never compares, 1 every section, n every n-th: not the first ones, joining a world would wait for them. */
    private static final int EVERY = 1024;
    /** Faces go straight into the land's memory on the graphics card, where nobody can read them any more. Another mod may want to look at a finished section, so only without one. */
    private static final boolean STRAIGHT = ee.vance.antimatter.core.Solo.alone();
    private static final ThreadLocal<Build> BUILD = ThreadLocal.withInitial(Build::new);
    private static final LongAdder built = new LongAdder(), gameNanos = new LongAdder(), timed = new LongAdder(), left = new LongAdder(), shared = new LongAdder();
    /** Counts new sets of tags: some blocks ask a tag whether a neighbor hides them. */
    static volatile int tags;
    private static final AtomicInteger turn = new AtomicInteger(), compared = new AtomicInteger(), differed = new AtomicInteger(), failed = new AtomicInteger();

    /** Next to other mods the first sections with something in them are compared at once: what a mod changed shows before anybody looks at the land. */
    private static volatile int early = ee.vance.antimatter.core.Solo.alone() ? 0 : 12;

    private Mesher() {
    }

    public static synchronized void newTags() {
        tags++;
    }

    public static boolean on() {
        return Feature.TERRAIN_MESHER.on();
    }

    /** Builds a section, or lets the game do it. */
    public static SectionCompiler.Results compile(SectionCompiler owner, SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, MeshCheck.Build game) {
        if (!on() || ShaderBridge.landUnknown() || ShaderBridge.land() != null) return game.build();
        if (turn.incrementAndGet() % EVERY == 0 || early > 0) return compared(owner, at, region, sorting, buffers, game);
        try {
            return build(owner, at, region, sorting, buffers, true, LeafCulling.on());
        } catch (Build.Left e) {
            left.increment();
            return game.build();
        } catch (Throwable t) {
            fail(at, buffers, t);
            return game.build();
        }
    }

    private static SectionCompiler.Results compared(SectionCompiler owner, SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, MeshCheck.Build game) {
        try {
            SectionCompiler.Results r = exact(owner, at, region, sorting, buffers, game);
            compared.incrementAndGet();
            if (early > 0 && !r.renderedLayers.isEmpty()) early--; // two threads at once: one more is compared
            boolean ours = Feature.TERRAIN_MESHER.on(), leaves = LeafCulling.on();
            if (ours && !leaves) return r;
            r.release();
            return ours ? build(owner, at, region, sorting, buffers, true, true) : game.build();
        } catch (Build.Left e) {
            left.increment();
            return game.build();
        } catch (Throwable t) {
            fail(at, buffers, t);
            return game.build();
        }
    }

    private static void different(SectionPos at, String how) {
        if (differed.getAndIncrement() < 20) Log.warn("Section " + at + " came out different: " + how);
        if (!on()) return;
        Guard.disable(Feature.TERRAIN_MESHER, "a section came out different");
        afresh();
    }

    /** What stands already may be as wrong: all of it once more, by the game. */
    private static void afresh() {
        if (Feature.SECTION_LISTS.on()) {
            SectionDraws.again();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        mc.schedule(() -> {
            if (mc.level != null) mc.levelExtractor.allChanged();
        });
    }

    /** Both ways without terrain.leafCull, which leaves out sides the game draws: what they build must be equal. */
    private static SectionCompiler.Results exact(SectionCompiler owner, SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, MeshCheck.Build game) {
        region.antimatter$whole = true;
        try {
            Supplier<SectionCompiler.Results> running = game::build, pure = Seam.reference(owner, at, region, sorting, buffers, running);
            Map<Long, Long> free = null;
            if (pure != running) { // compared with Mojang's compiler below: that one leaves bytes free which a loader's shader reads
                SectionCompiler.Results theirs = running.get();
                free = Free.of(theirs);
                theirs.release();
            }
            SectionCompiler.Results r = MeshCheck.both(() -> {
                long t = System.nanoTime();
                SectionCompiler.Results a = pure.get();
                gameNanos.add(System.nanoTime() - t);
                timed.increment();
                return a;
            }, () -> compile(owner, at, region, sorting, buffers), region, d -> different(at, d));
            String d = free == null ? null : Free.differs(free, Free.of(r));
            if (d != null) different(at, d);
            return r;
        } finally {
            region.antimatter$whole = false;
        }
    }

    /** Ours alone, byte for byte what the game builds. Throws when something is in the way; the buffers may then hold a rest (see {@link #empty}). */
    public static SectionCompiler.Results compile(SectionCompiler owner, SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers) {
        return compile(owner, at, region, sorting, buffers, false);
    }

    /** @param leaves terrain.leafCull: sides between leaves are left out, which the game does not do */
    public static SectionCompiler.Results compile(SectionCompiler owner, SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, boolean leaves) {
        return build(owner, at, region, sorting, buffers, false, leaves);
    }

    private static SectionCompiler.Results build(SectionCompiler owner, SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, boolean direct, boolean leaves) {
        Build b = BUILD.get();
        SectionCompiler.Results r = b.build(table(owner), at, region, sorting, buffers, direct && STRAIGHT, leaves);
        if (b.shared != 0) shared.add(b.shared);
        built.increment();
        return r;
    }

    private static void fail(SectionPos at, SectionBufferBuilderPack buffers, Throwable t) {
        empty(buffers);
        int n = failed.incrementAndGet();
        if (n <= 5) Log.warn("Section " + at + " is built by the game: " + t + where(t));
        if (n == 200) Guard.disable(Feature.TERRAIN_MESHER, "200 sections could not be built");
    }

    private static String where(Throwable t) {
        StackTraceElement[] s = t.getStackTrace();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(6, s.length); i++) b.append(" at ").append(s[i]);
        return b.toString();
    }

    /** Throws away what a build that failed half way left in the buffers. */
    public static void empty(SectionBufferBuilderPack buffers) {
        for (ChunkSectionLayer l : ChunkSectionLayer.values()) {
            ByteBufferBuilder b = buffers.buffer(l);
            ByteBufferBuilder.Result r = b.build();
            if (r != null) r.close();
            b.discard();
        }
    }

    private static Table table(SectionCompiler owner) {
        Table t = owner.antimatter$table;
        if (t != null) return t;
        synchronized (owner) {
            t = owner.antimatter$table;
            if (t == null) {
                t = new Table(owner);
                java.lang.invoke.VarHandle.releaseFence();
                owner.antimatter$table = t;
            }
            return t;
        }
    }

    public static String stats() {
        if (!OWN || !on()) return "Section compiler: the game's";
        long n = Math.max(1, built.sum());
        return String.format(Locale.ROOT, "Section compiler: own, %d sections%s, %d compared with the game's (which took %.0f us each), %d differed, %d with something of a mod left to the game, %d failed%s", built.sum(),
                "", compared.get(), gameNanos.sum() / 1e3 / Math.max(1, timed.sum()), differed.get(), left.sum(), failed.get(),
                LeafCulling.on() ? ", " + shared.sum() + " sides between leaves left out" : "");
    }
}
