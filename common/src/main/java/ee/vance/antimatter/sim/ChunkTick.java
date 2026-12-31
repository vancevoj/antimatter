package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Chunk ticking fast paths (feature sim.chunkTick, T0).
 *
 * <p><b>Ticking chunk list.</b> Every tick {@code ServerChunkCache.tickChunks} walks every chunk holder of the visible
 * map (with simulation distance 4 and a few forced chunks that is already ten times more holders than ticking chunks:
 * every holder out to ticket level 44) and asks each for its ticking chunk through a future. The holders whose answer
 * is not null, in map order, are what the loop keeps. That answer only changes when the visible map is replaced (the
 * chunk map swaps in a fresh copy on every change, never edits it in place), when a holder's ticking future is
 * replaced (one field, hooked), or when a pending ticking future completes (checked each tick). Between those the
 * same holders in the same order are handed to the unchanged vanilla loop, so the list, its shuffle and every draw
 * are the same.
 *
 * <p><b>Random ticks.</b> Vanilla draws a position per pick ({@code getBlockRandomPos}: the level's own LCG, not its
 * random source), allocates a {@code BlockPos} and pushes a profiler section, then reads the state from the section
 * and ticks it if the block or its fluid ticks randomly. Most picks hit stone, dirt or air. Here the LCG step and the
 * read happen on ints and the position object and profiler section are made only for picks that tick; the level's
 * {@code randValue} is written back before every tick call and read again after, so code that draws positions itself
 * sees the same sequence. Only with the profiler inactive (an active profiler would see fewer sections).
 */
public final class ChunkTick {
    private static int state;
    /** Bumped whenever any chunk holder's ticking future field is written. */
    public static volatile int futureEpoch;
    public static long rebuilds, reuses, picks, ticked, verified, mismatches, randomCalls, profilerActive;
    /** For the statistics: time in tickChunks and in the scheduled tick runs, summed since start. */
    public static long chunkPhaseTotalNs, ticksPhaseTotalNs;
    private static long chunkStart, ticksStart;

    /** The kept list of one chunk map (each level has its own). */
    public static final class Kept {
        Object lastMap;
        int lastEpoch;
        final ArrayList<ChunkHolder> ticking = new ArrayList<>();
        final ArrayList<CompletableFuture<?>> pending = new ArrayList<>();
    }

    /** Accessors the mixins implement. */
    public interface MapAccess {
        Long2ObjectLinkedOpenHashMap<ChunkHolder> am$visibleChunkMap();

        Kept am$kept();
    }

    public interface RandValue {
        int am$randValue();

        void am$setRandValue(int v);
    }

    private ChunkTick() {
    }

    public static boolean ready() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.SIM_CHUNK_TICK.on();
    }

    /** The random tick path: the feature is on and no foreign mixin needs vanilla's random tick loop. */
    public static boolean randomReady() {
        return ready() && randomOk;
    }

    private static volatile boolean randomOk;

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            String who = ForeignMixins.touchingCall("net.minecraft.server.level.ServerChunkCache", "tickChunks", Set.of("getChunks"));
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.server.level.ChunkMap", Set.of("getChunks", "promoteChunkMap"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.server.level.ChunkHolder", Set.of("getTickingChunk", "getTickingChunkFuture"));
            }
            if (who == null) {
                // Other injections into updateFutures (Fabric API's lifecycle events at addSaveDependency) leave the
                // ticking future alone; only an overwrite, a hook on prepareTickingChunk or a write of the field matters.
                who = ForeignMixins.touchingCall("net.minecraft.server.level.ChunkHolder", "updateFutures", Set.of("prepareTickingChunk"));
            }
            if (who == null) {
                who = fieldWritten("net.minecraft.server.level.ChunkHolder", "tickingChunkFuture");
            }
            if (who == null) {
                who = fieldWritten("net.minecraft.server.level.ChunkMap", "visibleChunkMap");
            }
            // The random tick path skips only vanilla's pick loop: injections at the head or at the return of
            // tickChunk still run (Corgilib, Data Anchor); anything else might sit in the skipped loop, so that path
            // steps aside alone.
            String whoRandom = injectedPastHead("net.minecraft.server.level.ServerLevel", "tickChunk");
            if (whoRandom == null) {
                whoRandom = ForeignMixins.touching("net.minecraft.world.level.Level", Set.of("getBlockRandomPos"));
            }
            if (whoRandom == null) {
                whoRandom = ForeignMixins.touching("net.minecraft.world.level.chunk.LevelChunkSection", Set.of("getBlockState", "isRandomlyTicking"));
            }
            randomOk = whoRandom == null;
            if (who != null) {
                Guard.disable(Feature.SIM_CHUNK_TICK, "another mod owns chunk ticking (" + who + ")");
                s = -1;
            } else if (whoRandom != null) {
                Log.info("sim.chunkTick: ticking chunk list kept between changes; random ticks stay vanilla (" + whoRandom + ")");
            } else {
                Log.info("sim.chunkTick: ticking chunk list kept between changes, random tick picks without objects");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_CHUNK_TICK, t);
            s = -1;
        }
        state = s;
        return s;
    }

    /**
     * The first foreign mixin on {@code className} that may write {@code field}: a PUTFIELD of it in the mixin's
     * code, an accessor setter for it, or an injection point naming it.
     */
    static String fieldWritten(String className, String field) {
        for (org.spongepowered.asm.mixin.extensibility.IMixinInfo mi : ForeignMixins.mixinsOf(className)) {
            if (mi.getClassName().startsWith("ee.vance.antimatter.")) {
                continue;
            }
            org.objectweb.asm.tree.ClassNode cn;
            try {
                cn = ee.vance.antimatter.platform.Names.readable(mi.getClassName(), mi.getClassNode(0));
            } catch (Throwable t) {
                return mi.getClassName() + " (unreadable)";
            }
            if (cn == null || cn.methods == null) {
                return mi.getClassName() + " (unreadable)";
            }
            for (org.objectweb.asm.tree.MethodNode mn : cn.methods) {
                if (mn.instructions != null) {
                    for (org.objectweb.asm.tree.AbstractInsnNode in : mn.instructions) {
                        if (in instanceof org.objectweb.asm.tree.FieldInsnNode f && f.getOpcode() == org.objectweb.asm.Opcodes.PUTFIELD
                                && f.name.equals(field)) {
                            return mi.getClassName() + "." + mn.name;
                        }
                    }
                }
                boolean setter = mn.desc.endsWith(")V") && !mn.desc.startsWith("()");
                for (java.util.List<org.objectweb.asm.tree.AnnotationNode> list : java.util.Arrays.asList(mn.visibleAnnotations, mn.invisibleAnnotations)) {
                    if (list == null) {
                        continue;
                    }
                    for (org.objectweb.asm.tree.AnnotationNode a : list) {
                        boolean accessor = a.desc.endsWith("/Accessor;");
                        if ((accessor ? setter && mentions(a, field) : mentions(a, field))) {
                            return mi.getClassName() + "." + mn.name;
                        }
                    }
                }
            }
        }
        return null;
    }

    /** True when any string value in the annotation (nested ones included) names {@code field}. */
    private static boolean mentions(org.objectweb.asm.tree.AnnotationNode a, String field) {
        if (a.values == null) {
            return false;
        }
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            Object v = a.values.get(i + 1);
            for (Object o : v instanceof java.util.List<?> l ? l : java.util.List.of(v)) {
                if (o instanceof org.objectweb.asm.tree.AnnotationNode inner ? mentions(inner, field)
                        : o instanceof String str && (str.equals(field) || str.contains(";" + field + ":") || str.contains("." + field + ":"))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The first foreign mixin on {@code className} that injects into {@code method} anywhere but its head or return. */
    static String injectedPastHead(String className, String method) {
        for (org.spongepowered.asm.mixin.extensibility.IMixinInfo mi : ForeignMixins.mixinsOf(className)) {
            if (mi.getClassName().startsWith("ee.vance.antimatter.")) {
                continue;
            }
            org.objectweb.asm.tree.ClassNode cn;
            try {
                cn = ee.vance.antimatter.platform.Names.readable(mi.getClassName(), mi.getClassNode(0));
            } catch (Throwable t) {
                return mi.getClassName() + " (unreadable)";
            }
            if (cn == null || cn.methods == null) {
                return mi.getClassName() + " (unreadable)";
            }
            for (org.objectweb.asm.tree.MethodNode mn : cn.methods) {
                if (mn.name.equals(method)) {
                    return mi.getClassName() + "." + mn.name;
                }
                for (java.util.List<org.objectweb.asm.tree.AnnotationNode> list : java.util.Arrays.asList(mn.visibleAnnotations, mn.invisibleAnnotations)) {
                    if (list == null) {
                        continue;
                    }
                    for (org.objectweb.asm.tree.AnnotationNode a : list) {
                        if (namesMethod(a, method) && !onlyHead(a) && !(wildcardOnly(a) && callsOutsideTickChunk(a))) {
                            return mi.getClassName() + "." + mn.name;
                        }
                    }
                }
            }
        }
        return null;
    }

    private static boolean namesMethod(org.objectweb.asm.tree.AnnotationNode a, String method) {
        if (a.values == null) {
            return false;
        }
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            if ("method".equals(a.values.get(i))) {
                Object v = a.values.get(i + 1);
                for (Object o : v instanceof java.util.List<?> l ? l : java.util.List.of(v)) {
                    String m = String.valueOf(o);
                    if (m.contains("*") || m.equals(method) || m.startsWith(method + "(")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static final Set<String> OUTSIDE_LOOP = Set.of("HEAD", "RETURN", "TAIL");
    /** Calls in tickChunk (the whole method, so a wildcard injector at any of them is taken seriously). */
    private static final Set<String> TICK_CHUNK_CALLS = Set.of("getPos", "isRaining", "isThundering", "getMinBlockX", "getMinBlockZ",
            "getProfiler", "push", "pop", "popPush", "nextInt", "nextDouble", "getBlockRandomPos", "findLightningTargetAround",
            "isRainingAt", "getCurrentDifficultyAt", "getGameRules", "getBoolean", "getEffectiveDifficulty", "getBlockState",
            "below", "getBlock", "create", "setTrap", "setAge", "setPos", "getX", "getY", "getZ", "addFreshEntity", "moveTo",
            "atBottomCenterOf", "setVisualOnly", "tickPrecipitation", "getSections", "isRandomlyTicking", "getSectionYFromSectionIndex",
            "sectionToBlockCoord", "randomTick", "getFluidState");

    /** True when every method selector of the injector is a wildcard. */
    private static boolean wildcardOnly(org.objectweb.asm.tree.AnnotationNode a) {
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            if ("method".equals(a.values.get(i))) {
                Object v = a.values.get(i + 1);
                for (Object o : v instanceof java.util.List<?> l ? l : java.util.List.of(v)) {
                    if (!String.valueOf(o).contains("*")) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * True when every {@code @At} of a wildcard injector is an INVOKE of a method tickChunk never calls (Sable wraps
     * {@code inEntityTickingRange} in every ServerLevel method): it cannot land in tickChunk at all.
     */
    private static boolean callsOutsideTickChunk(org.objectweb.asm.tree.AnnotationNode a) {
        boolean any = false;
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            if ("at".equals(a.values.get(i))) {
                Object v = a.values.get(i + 1);
                for (Object o : v instanceof java.util.List<?> l ? l : java.util.List.of(v)) {
                    if (!(o instanceof org.objectweb.asm.tree.AnnotationNode at) || !"INVOKE".equals(atValue(at))) {
                        return false;
                    }
                    String target = null;
                    for (int k = 0; at.values != null && k + 1 < at.values.size(); k += 2) {
                        if ("target".equals(at.values.get(k))) {
                            target = String.valueOf(at.values.get(k + 1));
                        }
                    }
                    if (target == null || target.contains("*")) {
                        return false;
                    }
                    int semi = target.indexOf(';');
                    int paren = target.indexOf('(');
                    String name = paren > 0 ? target.substring(semi >= 0 && semi < paren ? semi + 1 : 0, paren) : target;
                    if (name.contains(".")) {
                        name = name.substring(name.lastIndexOf('.') + 1);
                    }
                    if (TICK_CHUNK_CALLS.contains(name)) {
                        return false;
                    }
                    any = true;
                }
            }
        }
        return any;
    }

    /** True when every {@code @At} of the injector is HEAD, RETURN or TAIL (an injector without one, such as an overwrite, is not). */
    private static boolean onlyHead(org.objectweb.asm.tree.AnnotationNode a) {
        boolean any = false;
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            if ("at".equals(a.values.get(i))) {
                Object v = a.values.get(i + 1);
                for (Object o : v instanceof java.util.List<?> l ? l : java.util.List.of(v)) {
                    if (!(o instanceof org.objectweb.asm.tree.AnnotationNode at) || !OUTSIDE_LOOP.contains(String.valueOf(atValue(at)))) {
                        return false;
                    }
                    any = true;
                }
            }
        }
        return any;
    }

    private static String atValue(org.objectweb.asm.tree.AnnotationNode at) {
        if (at.values != null) {
            for (int i = 0; i + 1 < at.values.size(); i += 2) {
                if ("value".equals(at.values.get(i))) {
                    return String.valueOf(at.values.get(i + 1));
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ ticking chunk list

    /**
     * The holders of {@code map} whose ticking chunk is not null, in the map's order: exactly the ones vanilla's
     * filter keeps. Rebuilt when the map object, a holder's ticking future, or a pending future's state changed.
     */
    public static Iterable<ChunkHolder> tickingHolders(MapAccess access) {
        Long2ObjectLinkedOpenHashMap<ChunkHolder> map = access.am$visibleChunkMap();
        Kept k = access.am$kept();
        int epoch = futureEpoch;
        boolean valid = map == k.lastMap && epoch == k.lastEpoch;
        if (valid) {
            for (int i = 0, n = k.pending.size(); i < n; i++) {
                if (k.pending.get(i).isDone()) {
                    valid = false;
                    break;
                }
            }
        }
        if (valid) {
            reuses++;
            return k.ticking;
        }
        rebuilds++;
        k.ticking.clear();
        k.pending.clear();
        k.lastMap = null;
        for (ChunkHolder h : map.values()) {
            CompletableFuture<?> f = h.getTickingChunkFuture();
            if (!f.isDone()) {
                k.pending.add(f);
            }
            if (h.getTickingChunk() != null) {
                k.ticking.add(h);
            }
        }
        k.lastMap = map;
        k.lastEpoch = epoch;
        return k.ticking;
    }

    // ------------------------------------------------------------------ random ticks

    /**
     * The "tickBlocks" part of {@code ServerLevel.tickChunk}, after its profiler section was entered. Returns false
     * (nothing done) when the profiler is active, so vanilla runs instead.
     */
    public static boolean randomTicks(ServerLevel level, LevelChunk chunk, int speed, ProfilerFiller profiler) {
        randomCalls++;
        if (profiler != InactiveProfiler.INSTANCE) {
            profilerActive++;
            return false;
        }
        if (speed > 0) {
            RandValue rv = (RandValue) level;
            RandomSource random = level.random;
            int x0 = chunk.getPos().getMinBlockX();
            int z0 = chunk.getPos().getMinBlockZ();
            LevelChunkSection[] sections = chunk.getSections();
            for (int s = 0; s < sections.length; s++) {
                LevelChunkSection section = sections[s];
                if (!section.isRandomlyTicking()) {
                    continue;
                }
                int y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(s));
                int r = rv.am$randValue();
                for (int l = 0; l < speed; l++) {
                    r = r * 3 + 1013904223;
                    int v = r >> 2;
                    int dx = v & 15, dy = v >> 16 & 15, dz = v >> 8 & 15;
                    BlockState bs = section.getBlockState(dx, dy, dz);
                    picks++;
                    if (bs.isRandomlyTicking()) {
                        rv.am$setRandValue(r);
                        BlockPos pos = new BlockPos(x0 + dx, y0 + dy, z0 + dz);
                        bs.randomTick(level, pos, random);
                        FluidState fs = bs.getFluidState();
                        if (fs.isRandomlyTicking()) {
                            fs.randomTick(level, pos, random);
                        }
                        ticked++;
                        r = rv.am$randValue();
                    } else {
                        FluidState fs = bs.getFluidState();
                        if (fs.isRandomlyTicking()) {
                            rv.am$setRandValue(r);
                            fs.randomTick(level, new BlockPos(x0 + dx, y0 + dy, z0 + dz), random);
                            ticked++;
                            r = rv.am$randValue();
                        }
                    }
                }
                rv.am$setRandValue(r);
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ phase timers (sim.stats)

    public static void chunkPhaseStart() {
        chunkStart = ee.vance.antimatter.probe.Watch.on() ? System.nanoTime() : 0;
    }

    public static void chunkPhaseEnd() {
        if (chunkStart != 0) {
            chunkPhaseTotalNs += System.nanoTime() - chunkStart;
            chunkStart = 0;
        }
    }

    public static void ticksPhaseStart() {
        ticksStart = ee.vance.antimatter.probe.Watch.on() ? System.nanoTime() : 0;
    }

    public static void ticksPhaseEnd() {
        if (ticksStart != 0) {
            ticksPhaseTotalNs += System.nanoTime() - ticksStart;
            ticksStart = 0;
        }
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT,
                "chunk tick: list rebuilt %d, reused %d (verified %d, mismatches %d); random tick calls %d (profiler active %d), picks %d, ticked %d", rebuilds, reuses, verified, mismatches, randomCalls, profilerActive, picks, ticked);
    }
}
