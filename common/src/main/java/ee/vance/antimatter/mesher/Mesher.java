package ee.vance.antimatter.mesher;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import net.neoforged.neoforge.common.NeoForgeConfig;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Entry from vanilla's section rebuild task. With {@code terrain.mesher} on, sections are compiled by
 * {@link FastCompiler}; any throwable drops what it wrote and the section is compiled by vanilla instead. A sample of
 * sections is compiled both ways and compared byte for byte ({@code terrain.mesherVerify}); those always use vanilla's
 * result, and a difference sends the block state involved to vanilla's per-block path for the session (or, when it
 * cannot be pinned to a state, turns the mesher off).
 */
public final class Mesher {
    private static volatile FastCompiler fast;
    private static volatile SectionCompiler fastFor;
    private static volatile int ready; // 0 unknown, 1 ok, -1 off
    private static final AtomicLong COMPILES = new AtomicLong();
    private static final AtomicLong FAST = new AtomicLong();
    private static final AtomicLong FALLBACKS = new AtomicLong();
    private static final AtomicLong VERIFIED = new AtomicLong();
    private static final AtomicLong MISMATCHES = new AtomicLong();
    private static final AtomicLong FAST_NS = new AtomicLong();
    /** Thread CPU time of both compiles of the verified sections (the same sections, so a fair in-game comparison). */
    private static final AtomicLong VERIFY_FAST_CPU = new AtomicLong();
    private static final AtomicLong VERIFY_VANILLA_CPU = new AtomicLong();
    private static final java.lang.management.ThreadMXBean MX = java.lang.management.ManagementFactory.getThreadMXBean();
    private static final ThreadLocal<SectionBufferBuilderPack> SCRATCH = new ThreadLocal<>();
    private static final ThreadLocal<SectionBufferBuilderPack> SCRATCH2 = new ThreadLocal<>();
    /** Differences that disappeared when both compiles ran again (the world changed under the first pair). */
    private static final AtomicLong UNSTABLE = new AtomicLong();
    private static volatile int unattributed;
    private static final AtomicLong HANDED = new AtomicLong();

    /** This section holds a block that only the loader's own chunk building can draw. */
    static final class HandOver extends RuntimeException {
        static final HandOver NOW = new HandOver();

        private HandOver() {
            super("a model with a renderer of its own", null, false, false);
        }
    }

    private Mesher() {
    }

    public static SectionCompiler.Results compile(SectionCompiler vanilla, SectionPos pos, RenderChunkRegion region, VertexSorting sorting,
                                                  SectionBufferBuilderPack pack, List<AddSectionGeometryEvent.AdditionalSectionRenderer> extra,
                                                  Operation<SectionCompiler.Results> original) {
        boolean fastOk = Feature.TERRAIN_MESHER.on() && usable(vanilla);
        // terrain.farTerrain: far sections are built simplified by the fast path only (never compared with vanilla)
        int far = ee.vance.antimatter.terrain.FarTerrain.decide(pos.x(), pos.y(), pos.z(), fastOk);
        if (!fastOk) {
            return original.call(pos, region, sorting, pack, extra);
        }
        long n = COMPILES.incrementAndGet();
        int every = Config.mesherVerify;
        boolean plan = every > 0;
        boolean verify = far == 0 && every > 0 && (n <= Config.mesherVerifyFirst || !plan && n % every == 0);
        FastCompiler fc = fast;
        if (verify) {
            return verified(fc, vanilla, pos, region, sorting, pack, extra, original);
        }
        long t0 = System.nanoTime();
        SectionCompiler.Results r;
        try {
            r = fc.compile(pos, region, sorting, pack, extra, far);
            FAST.incrementAndGet();
            FAST_NS.addAndGet(System.nanoTime() - t0);
        } catch (HandOver own) {
            HANDED.incrementAndGet();
            MeshCompare.resetPack(pack);
            if (far != 0) {
                ee.vance.antimatter.terrain.FarTerrain.builtFull(pos.x(), pos.y(), pos.z());
            }
            return original.call(pos, region, sorting, pack, extra);
        } catch (Throwable t) {
            fellBack(t, pos);
            MeshCompare.resetPack(pack);
            if (far != 0) {
                ee.vance.antimatter.terrain.FarTerrain.builtFull(pos.x(), pos.y(), pos.z()); // vanilla builds it full
            }
            return original.call(pos, region, sorting, pack, extra);
        }
        // far sections differ from vanilla on purpose: the plan never checks them
        if (far == 0 && plan && (FastCompiler.lastUnchecked() || n % ((long) every * QUIET_FACTOR) == 0)) {
            return checkAfter(r, fc, vanilla, pos, region, sorting, pack, extra, original);
        }
        return r;
    }

    /** Quiet rate: one in terrain.mesherVerify x this many compiles of only proven states (64 x 4 = 1 in 256). */
    static final int QUIET_FACTOR = Math.max(1, 4);
    private static final AtomicLong PLAN_CHECKS = new AtomicLong();
    private static final AtomicLong PLAN_NEW = new AtomicLong();
    /**
     * Vanilla CPU of the plan's checks. Kept apart from the full verifications' counters: a check has no paired fast
     * CPU sample, and a check that differs is counted once more by the full verification it hands over to.
     */
    private static final AtomicLong PLAN_VANILLA_CPU = new AtomicLong();

    /**
     * The fast result {@code ours} is already in {@code pack}: vanilla's compile goes to a scratch pack and the two
     * are compared. Equal: the fast result stays and its states count as proven. Different: the fast result is
     * released and the section takes the full verification (fast again in a scratch pack, vanilla's into
     * {@code pack}, a second pair to tell an unstable world from a mesher difference), which returns vanilla's.
     */
    private static SectionCompiler.Results checkAfter(SectionCompiler.Results ours, FastCompiler fc, SectionCompiler vanilla, SectionPos pos,
                                                      RenderChunkRegion region, VertexSorting sorting, SectionBufferBuilderPack pack,
                                                      List<AddSectionGeometryEvent.AdditionalSectionRenderer> extra,
                                                      Operation<SectionCompiler.Results> original) {
        PLAN_CHECKS.incrementAndGet();
        if (FastCompiler.lastUnchecked()) {
            PLAN_NEW.incrementAndGet();
        }
        SectionBufferBuilderPack scratch = scratch2();
        boolean same;
        try {
            long c1 = MX.getCurrentThreadCpuTime();
            Operation<SectionCompiler.Results> reference = ee.vance.antimatter.platform.Seam.reference(vanilla, original);
            if (bare(reference, original)) {
                MeshCompare.Diff d = differsBare(fc, reference, pos, region, sorting, extra);
                PLAN_VANILLA_CPU.addAndGet(MX.getCurrentThreadCpuTime() - c1);
                if (d == null) {
                    FastCompiler.markChecked();
                    return ours;
                }
                ours.release();
                MeshCompare.resetPack(pack);
                mismatch(pos, region, d);
                return original.call(pos, region, sorting, pack, extra);
            }
            SectionCompiler.Results theirs = reference.call(pos, region, sorting, scratch, extra);
            PLAN_VANILLA_CPU.addAndGet(MX.getCurrentThreadCpuTime() - c1);
            try {
                same = MeshCompare.compare(theirs, ours) == null;
            } finally {
                theirs.release();
                scratch.discardAll();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_MESHER, t);
            return ours;
        }
        if (same) {
            FastCompiler.markChecked();
            return ours;
        }
        ours.release();
        MeshCompare.resetPack(pack);
        return verified(fc, vanilla, pos, region, sorting, pack, extra, original);
    }

    private static SectionCompiler.Results verified(FastCompiler fc, SectionCompiler vanilla, SectionPos pos, RenderChunkRegion region, VertexSorting sorting,
                                                    SectionBufferBuilderPack pack, List<AddSectionGeometryEvent.AdditionalSectionRenderer> extra,
                                                    Operation<SectionCompiler.Results> original) {
        Operation<SectionCompiler.Results> reference = ee.vance.antimatter.platform.Seam.reference(vanilla, original);
        if (bare(reference, original)) {
            return verifiedBare(fc, reference, pos, region, sorting, pack, extra, original);
        }
        SectionBufferBuilderPack scratch = scratch1();
        SectionCompiler.Results ours;
        try {
            long c0 = MX.getCurrentThreadCpuTime();
            ours = fc.compile(pos, region, sorting, scratch, extra);
            VERIFY_FAST_CPU.addAndGet(MX.getCurrentThreadCpuTime() - c0);
        } catch (HandOver own) {
            HANDED.incrementAndGet();
            MeshCompare.resetPack(scratch);
            return original.call(pos, region, sorting, pack, extra);
        } catch (Throwable t) {
            fellBack(t, pos);
            MeshCompare.resetPack(scratch);
            return original.call(pos, region, sorting, pack, extra);
        }
        long c1 = MX.getCurrentThreadCpuTime();
        SectionCompiler.Results theirs = reference.call(pos, region, sorting, pack, extra);
        VERIFY_VANILLA_CPU.addAndGet(MX.getCurrentThreadCpuTime() - c1);
        try {
            MeshCompare.Diff d = MeshCompare.compare(theirs, ours);
            VERIFIED.incrementAndGet();
            if (d == null) {
                FastCompiler.markChecked();
            }
            if (d != null) {
                // While chunks load, the game thread changes light and blocks under running compiles: the two
                // compiles above may have read different worlds. Compile both again back to back into the scratch
                // pack; only a difference that survives that is the mesher's.
                ours.release();
                scratch.discardAll();
                ours = fc.compile(pos, region, sorting, scratch, extra);
                SectionBufferBuilderPack scratch2 = scratch2();
                SectionCompiler.Results again = reference.call(pos, region, sorting, scratch2, extra);
                MeshCompare.Diff d2;
                try {
                    d2 = MeshCompare.compare(again, ours);
                } finally {
                    again.release();
                    scratch2.discardAll();
                }
                if (d2 == null) {
                    UNSTABLE.incrementAndGet();
                } else {
                    MISMATCHES.incrementAndGet();
                    mismatch(pos, region, d2);
                }
            }
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_MESHER, t);
        } finally {
            ours.release();
            scratch.discardAll();
        }
        return theirs;
    }

    /**
     * The reference is a compiler without our hooks (Fabric API's renderer is there) and a shader pack wants to know every quad's block. That compiler
     * records none of it: good to compare with, never to draw. Until 0.5.16 its result was drawn, and packs took grass and leaves around the player for
     * plain blocks.
     */
    private static boolean bare(Operation<SectionCompiler.Results> reference, Operation<SectionCompiler.Results> original) {
        return reference != original && ee.vance.antimatter.api.ShaderBridge.terrainVertex() != null;
    }

    /** Both sides without the pack's data (which adds copies of blocks in other layers), each in a scratch pack; twice when they differ, see {@link #verified}. */
    private static MeshCompare.Diff differsBare(FastCompiler fc, Operation<SectionCompiler.Results> reference, SectionPos pos, RenderChunkRegion region,
                                                VertexSorting sorting, List<AddSectionGeometryEvent.AdditionalSectionRenderer> extra) {
        SectionBufferBuilderPack a = scratch1(), b = scratch2();
        MeshCompare.Diff d = null;
        ExtRecorder.quiet(true);
        try {
            for (int round = 0; round < 2; round++) {
                SectionCompiler.Results ours = null, theirs = null;
                try {
                    ours = fc.compile(pos, region, sorting, a, extra);
                    theirs = reference.call(pos, region, sorting, b, extra);
                    d = MeshCompare.compare(theirs, ours);
                } finally {
                    if (ours != null) ours.release();
                    if (theirs != null) theirs.release();
                    MeshCompare.resetPack(a);
                    MeshCompare.resetPack(b);
                }
                if (d == null) {
                    if (round > 0) UNSTABLE.incrementAndGet();
                    break;
                }
            }
        } finally {
            ExtRecorder.quiet(false);
        }
        VERIFIED.incrementAndGet();
        if (d != null) MISMATCHES.incrementAndGet();
        return d;
    }

    /** {@link #verified} with a reference that cannot be drawn: ours is, once it has proven equal, and the running game's own result otherwise. */
    private static SectionCompiler.Results verifiedBare(FastCompiler fc, Operation<SectionCompiler.Results> reference, SectionPos pos, RenderChunkRegion region,
                                                        VertexSorting sorting, SectionBufferBuilderPack pack,
                                                        List<AddSectionGeometryEvent.AdditionalSectionRenderer> extra, Operation<SectionCompiler.Results> original) {
        try {
            MeshCompare.Diff d = differsBare(fc, reference, pos, region, sorting, extra);
            if (d == null) {
                FastCompiler.markChecked();
                return fc.compile(pos, region, sorting, pack, extra);
            }
            mismatch(pos, region, d);
        } catch (HandOver own) {
            HANDED.incrementAndGet();
        } catch (Throwable t) {
            fellBack(t, pos);
        }
        MeshCompare.resetPack(pack);
        return original.call(pos, region, sorting, pack, extra);
    }

    private static SectionBufferBuilderPack scratch1() {
        SectionBufferBuilderPack p = SCRATCH.get();
        if (p == null) {
            p = new SectionBufferBuilderPack();
            SCRATCH.set(p);
        }
        return p;
    }

    private static SectionBufferBuilderPack scratch2() {
        SectionBufferBuilderPack p = SCRATCH2.get();
        if (p == null) {
            p = new SectionBufferBuilderPack();
            SCRATCH2.set(p);
        }
        return p;
    }

    private static void mismatch(SectionPos pos, RenderChunkRegion region, MeshCompare.Diff d) {
        net.minecraft.world.level.block.state.BlockState state = null;
        BlockPos p = null;
        if (d.vertex() >= 0) {
            BlockPos o = pos.origin();
            p = BlockPos.containing(o.getX() + d.x(), o.getY() + d.y(), o.getZ() + d.z());
            try {
                state = region.getBlockState(p);
            } catch (Throwable ignored) {
                // a vertex outside the region: not tied to a block we can name
            }
        }
        if (state != null) {
            if (StateInfo.deny(state)) {
                Log.info("Mesher: " + state + " meshed differently from vanilla at " + p + " (" + d + "); it uses vanilla's code from now on");
                if (StateInfo.deniedCount() > 32) {
                    Guard.disable(Feature.TERRAIN_MESHER, "more than 32 block states meshed differently from vanilla");
                }
            } else if (++unattributed >= 4) {
                // Already on vanilla's path and still different: the difference is not where we looked.
                Guard.disable(Feature.TERRAIN_MESHER, "sections still differ from vanilla after sending " + state + " to vanilla's path (" + d + ")");
            }
            return;
        }
        if (++unattributed >= 4) {
            Guard.disable(Feature.TERRAIN_MESHER, "sections differ from vanilla in a way not tied to one block (" + d + ")");
        } else {
            Log.info("Mesher: section " + pos + " differs from vanilla (" + d + "), vanilla's result used");
        }
    }

    private static void fellBack(Throwable t, SectionPos pos) {
        long f = FALLBACKS.incrementAndGet();
        if (f <= 3) {
            Log.warn("Mesher: section " + pos + " fell back to vanilla: " + t);
        }
        if (f == 64) {
            Guard.disable(Feature.TERRAIN_MESHER, "64 sections failed in the fast mesher (last: " + t + ")");
        }
    }

    /** One-time gates: tables readable, no foreign mixin in what the mesher replaces, NeoForge's light pipeline off. */
    private static boolean usable(SectionCompiler vanilla) {
        if (NeoForgeConfig.CLIENT.experimentalForgeLightPipelineEnabled.get()) {
            return false;
        }
        if (fastFor != vanilla) {
            synchronized (Mesher.class) {
                if (fastFor != vanilla) {
                    fast = new FastCompiler(vanilla);
                    fastFor = vanilla;
                }
            }
        }
        if (ready == 0) {
            synchronized (Mesher.class) {
                if (ready == 0) {
                    String why = !FastCompiler.TABLES_OK ? "vanilla AO tables not readable" : MesherAudit.check();
                    if (why != null) {
                        ready = -1;
                        Guard.disable(Feature.TERRAIN_MESHER, "foreign code in what the mesher replaces: " + why);
                    } else {
                        StateInfo.simpleOk = MesherAudit.simpleModelsPure();
                        StateInfo.weightedOk = MesherAudit.weightedModelsPure();
                        StateInfo.multipartOk = MesherAudit.multipartModelsPure();
                        Snapshot.LightRead.OK = MesherAudit.lightReadsPure();
                        FastCompiler.yMajorOrder = MesherAudit.modernFixOrder();
                        FastCompiler.emitVanilla = MesherAudit.emitHooked();
                        FastCompiler.fluidsVanilla = MesherAudit.fluidHooked();
                        FastCompiler.cullVanilla = MesherAudit.cullHooked();
                        Snapshot.lightColorVanilla = MesherAudit.lightColorHooked();
                        StateInfo.invalidateAll();
                        ready = 1;
                        Log.info("Mesher: fast section compiler on (verify 1 in " + Config.mesherVerify + " after the first " + Config.mesherVerifyFirst + ")");
                    }
                }
            }
        }
        return ready == 1;
    }

    /** The fast compiler is in use this session (what terrain.farTerrain needs to build far sections). */
    public static boolean fastReady() {
        return ready == 1 && Feature.TERRAIN_MESHER.on();
    }

    public static String stats() {
        long fs = FAST.get();
        long v = VERIFIED.get();
        return String.format(java.util.Locale.ROOT,
                "mesher %s: %d sections fast (%.0f us wall avg), %d fell back, %d handed to the loader, %d verified (CPU per section on the same sections: fast %.0f us, vanilla %.0f us), %d differed, %d changed under the compile, %d states on vanilla's path; verification plan %s: %d checks after the fast compile (vanilla %.0f us each), %d of them for new states",
                Feature.TERRAIN_MESHER.on() ? "on" : "off", fs, fs == 0 ? 0.0 : FAST_NS.get() / 1e3 / fs, FALLBACKS.get(), HANDED.get(), v,
                v == 0 ? 0.0 : VERIFY_FAST_CPU.get() / 1e3 / v, v == 0 ? 0.0 : VERIFY_VANILLA_CPU.get() / 1e3 / v, MISMATCHES.get(), UNSTABLE.get(), StateInfo.deniedCount(),
                "on", PLAN_CHECKS.get(), PLAN_CHECKS.get() == 0 ? 0.0 : PLAN_VANILLA_CPU.get() / 1e3 / PLAN_CHECKS.get(), PLAN_NEW.get());
    }
}
