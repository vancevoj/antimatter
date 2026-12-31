package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * terrain.farTerrain (T3, on by default as the switch for Distant Terrain) with terrain.farTerrainMode (Auto by default:
 * simplified on integrated graphics, full on discrete or unknown graphics; Full; Simplified): while simplified, sections
 * beyond the far distance (two thirds of the render distance) are built with fewer quads by the fast section compiler. Rules: plants (small decorative blocks are left out), caves
 * (faces toward air with sky light 0 and block light 0 are left out), merge (solid quads get flat light and the first
 * model variant, so terrain.mergeFaces can join them; only while that merge is active).
 *
 * <p>Which sections are far is decided when a section is compiled, from the camera position of the last frame, and
 * remembered per section. Once every 8 frames the render thread looks at the visible sections: a far one that came
 * inside the band (far distance minus half a chunk), or every far one while the feature is off, is marked for a
 * rebuild at once (vanilla schedules it like any changed section, and its old mesh is drawn until the new one is
 * uploaded); a full one beyond the band is marked only while no section waits for a build, at most 64 per pass.
 */
public final class FarTerrain {
    public static final int PLANTS = 1;
    public static final int CAVES = 2;
    public static final int MERGE = 4;
    /** Rules counted separately: plants, caves. */
    public static final int RULES = 2;
    /** Layers counted separately: solid, cutout_mipped, cutout, translucent, other. */
    public static final int LAYERS = 5;
    private static final String[] LAYER_NAMES = {"solid", "cutout_mipped", "cutout", "translucent", "other"};
    /** Frames between two passes over the visible sections (swaps arrive in batches, so reused frames survive between). */
    private static final int EVERY = 8;
    /** Outward swaps per pass at most. */
    private static final int OUTWARD_MAX = 64;

    private static final int ALL_RULES = PLANTS | CAVES | MERGE;

    // render thread writes, section workers read
    private static volatile double camX;
    private static volatile double camZ;
    /** Far distance in chunks, 0 while the feature is off or cannot work. */
    private static volatile int from;
    private static volatile int rules;

    /** Sections whose last build was far (section keys). Guarded by itself. */
    private static final LongOpenHashSet FAR = new LongOpenHashSet();
    /**
     * Sections whose last build was full while the feature worked (guarded by FAR). A section in neither set was never
     * built here, so it takes the first build rule (far from the far distance on, without the band).
     */
    private static final LongOpenHashSet FULL = new LongOpenHashSet();
    /**
     * Sections marked for a swap and the pass that marked them, until their compile starts (guarded by FAR): a later
     * pass must not mark them again, which would cancel the build already queued.
     */
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap MARKED = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
    /** Passes after which a mark whose compile never started (cancelled, out of view) may be given again. */
    private static final long MARK_PASSES = 64;
    private static volatile int farCount;
    /** Auto's choice for this adapter, known once the adapter was probed (null before). */
    private static volatile Boolean autoSimplified;
    private static long frame;
    private static ClientLevel lastLevel;
    private static int lastFrom = -1;

    // counters
    private static final AtomicLongArray SAVED = new AtomicLongArray(RULES * LAYERS);
    private static final AtomicLongArray EMITTED = new AtomicLongArray(LAYERS);
    private static final AtomicLong COMPILES = new AtomicLong();
    private static final AtomicLong PLANT_BLOCKS = new AtomicLong();
    private static long inward;
    private static long outward;

    private FarTerrain() {
    }

    // ---------------------------------------------------------------- section workers

    /**
     * Section worker, before a compile: the rules for this section (0: full). {@code fast} is false when the compile
     * goes to vanilla's compiler, which builds full sections only.
     */
    public static int decide(int sx, int sy, int sz, boolean fast) {
        int d = from;
        if (d <= 0 || !fast) {
            if (farCount > 0) {
                record(SectionPos.asLong(sx, sy, sz), false);
            }
            return 0;
        }
        long key = SectionPos.asLong(sx, sy, sz);
        double dist = FarZone.distance(camX, camZ, sx, sz);
        boolean far;
        synchronized (FAR) {
            if (!MARKED.isEmpty()) MARKED.remove(key);
            far = FarZone.far(FarZone.previous(FAR.contains(key), FULL.contains(key)), dist, d);
            store(key, far);
        }
        if (!far) {
            return 0;
        }
        COMPILES.incrementAndGet();
        int r = rules;
        if ((r & MERGE) != 0 && !Terrain.mergeFaces) {
            r &= ~MERGE; // flat light only pays when the solid layer's merge joins the faces
        }
        return r;
    }

    /** Section worker: a far compile failed and vanilla's compiler built the section full instead. */
    public static void builtFull(int sx, int sy, int sz) {
        record(SectionPos.asLong(sx, sy, sz), false);
    }

    private static void record(long key, boolean far) {
        synchronized (FAR) {
            if (!MARKED.isEmpty()) MARKED.remove(key);
            store(key, far);
        }
    }

    /** Holding FAR's lock: remember the kind of a section's last build (full ones only while the feature works). */
    private static void store(long key, boolean far) {
        if (far) {
            FULL.remove(key);
            if (FAR.add(key)) farCount = FAR.size();
        } else {
            if (FAR.remove(key)) farCount = FAR.size();
            if (from > 0) FULL.add(key);
            else if (!FULL.isEmpty()) FULL.remove(key);
        }
    }

    /**
     * Whether Auto simplifies on this adapter: integrated graphics (IGPU_MID, IGPU_LOW) and entry class discrete cards
     * yes, other discrete, high class integrated or unknown graphics no. False until the adapter was probed.
     */
    public static boolean autoSimplified() {
        Boolean a = autoSimplified;
        if (a == null) {
            if (!ee.vance.antimatter.machine.Machine.ready()) return false;
            a = ee.vance.antimatter.early.HardwareDefaults.farSimplified("auto", ee.vance.antimatter.early.HardwareDefaults.qualityClass(
                    ee.vance.antimatter.machine.Machine.gpuKind, ee.vance.antimatter.machine.Machine.glVendor, ee.vance.antimatter.machine.Machine.glRenderer,
                    ee.vance.antimatter.machine.Machine.vramKb));
            autoSimplified = a;
        }
        return a;
    }

    /** Whether distant sections are built simplified now: the mode (Auto by the adapter). */
    static boolean simplified() {
        String mode = ee.vance.antimatter.core.Config.farTerrainMode;
        return "auto".equals(mode) ? autoSimplified() : "simplified".equals(mode);
    }

    /** Index of a chunk layer in the counters. */
    public static int layer(RenderType rt) {
        if (rt == RenderType.solid()) return 0;
        if (rt == RenderType.cutoutMipped()) return 1;
        if (rt == RenderType.cutout()) return 2;
        if (rt == RenderType.translucent()) return 3;
        return 4;
    }

    /** Counter slot of a rule (0 plants, 1 caves) and a layer index. */
    public static int slot(int rule, int layer) {
        return rule * LAYERS + layer;
    }

    /** Section worker: quads a far compile wrote into one layer. */
    public static void emitted(RenderType rt, int quads) {
        EMITTED.addAndGet(layer(rt), quads);
    }

    /** Section worker: quads a far compile left out (by {@link #slot}) and blocks the plant rule left out. */
    public static void compiled(long[] saved, int plants) {
        for (int i = 0; i < saved.length; i++) {
            if (saved[i] != 0) {
                SAVED.addAndGet(i, saved[i]);
            }
        }
        PLANT_BLOCKS.addAndGet(plants);
    }

    // ---------------------------------------------------------------- render thread

    /** LevelRenderer.compileSections, before vanilla schedules the dirty visible sections. */
    public static void scan(List<SectionRenderDispatcher.RenderSection> visible, SectionRenderDispatcher dispatcher, ClientLevel level, Camera camera) {
        if (level != lastLevel) {
            lastLevel = level;
            synchronized (FAR) {
                FAR.clear();
                FULL.clear();
                MARKED.clear();
                farCount = 0;
            }
        }
        Minecraft mc = Minecraft.getInstance();
        int rd = mc.options.getEffectiveRenderDistance();
        boolean on = Feature.FAR_TERRAIN.on() && simplified() && ee.vance.antimatter.mesher.Mesher.fastReady() && level != null;
        int d = on ? FarZone.from(0, rd) : 0;
        var pos = camera.getPosition();
        camX = pos.x;
        camZ = pos.z;
        int r = ALL_RULES;
        if (level != null && !level.dimensionType().hasSkyLight()) {
            r &= ~CAVES; // no sky light at all: every face toward air would count as a cave face
        }
        rules = r;
        from = d;
        if (d != lastFrom) {
            if (d <= 0 || lastFrom > 0) {
                synchronized (FAR) {
                    FULL.clear(); // full builds at another far distance (or while off) do not count as known
                }
            }
            if (lastFrom >= 0) {
                Log.info("Distant terrain: " + (d > 0 ? "simplified beyond " + d + " chunks" : "full"));
            }
            lastFrom = d;
        }
        if (++frame % EVERY != 0 || farCount == 0 && d <= 0) {
            return;
        }
        boolean idle = dispatcher.getToBatchCount() == 0;
        long pass = frame / EVERY;
        int out = 0;
        for (int i = 0, n = visible.size(); i < n; i++) {
            SectionRenderDispatcher.RenderSection s = visible.get(i);
            if (s.isDirty()) {
                continue;
            }
            SectionRenderDispatcher.CompiledSection cs = s.getCompiled();
            if (cs == SectionRenderDispatcher.CompiledSection.UNCOMPILED) {
                continue;
            }
            BlockPos o = s.getOrigin();
            int sx = o.getX() >> 4;
            int sz = o.getZ() >> 4;
            long key = SectionPos.asLong(sx, o.getY() >> 4, sz);
            boolean builtFar;
            long marked;
            synchronized (FAR) {
                builtFar = FAR.contains(key);
                marked = MARKED.getOrDefault(key, -MARK_PASSES);
            }
            if (pass - marked < MARK_PASSES) {
                continue; // its build is queued
            }
            int swap = FarZone.swap(builtFar, FarZone.distance(camX, camZ, sx, sz), d);
            if (swap == 1) {
                mark(key, pass);
                s.setDirty(false);
                inward++;
            } else if (swap == 2 && idle && out < OUTWARD_MAX && !cs.hasNoRenderableLayers()) {
                mark(key, pass);
                s.setDirty(false);
                outward++;
                out++;
            }
        }
        if (pass % 64 == 0) {
            synchronized (FAR) {
                MARKED.long2LongEntrySet().removeIf(e -> pass - e.getLongValue() >= MARK_PASSES);
            }
        }
        if (frame % (EVERY * 32) == 0 && farCount + fullCount() > 4096) {
            prune(rd + 3);
        }
    }

    private static int fullCount() {
        synchronized (FAR) {
            return FULL.size();
        }
    }

    private static void mark(long key, long pass) {
        synchronized (FAR) {
            MARKED.put(key, pass);
        }
    }

    /** Forget far sections well outside the render distance (they are rebuilt from scratch when they come back). */
    private static void prune(int chunks) {
        synchronized (FAR) {
            for (LongIterator it = FAR.iterator(); it.hasNext(); ) {
                long k = it.nextLong();
                if (FarZone.distance(camX, camZ, SectionPos.x(k), SectionPos.z(k)) > chunks) {
                    it.remove();
                }
            }
            farCount = FAR.size();
            for (LongIterator it = FULL.iterator(); it.hasNext(); ) {
                long k = it.nextLong();
                if (FarZone.distance(camX, camZ, SectionPos.x(k), SectionPos.z(k)) > chunks) {
                    it.remove();
                }
            }
        }
    }

    // ---------------------------------------------------------------- counters

    private static String ruleNames(int mask) {
        StringBuilder b = new StringBuilder();
        if ((mask & PLANTS) != 0) b.append("plants");
        if ((mask & CAVES) != 0) b.append(b.isEmpty() ? "" : ", ").append("caves");
        if ((mask & MERGE) != 0) b.append(b.isEmpty() ? "" : ", ").append("merge");
        return b.isEmpty() ? "none" : b.toString();
    }

    private static String perLayer(java.util.function.IntToLongFunction value) {
        StringBuilder b = new StringBuilder();
        for (int l = 0; l < LAYERS; l++) {
            long v = value.applyAsLong(l);
            if (v != 0) b.append(b.isEmpty() ? "" : ", ").append(LAYER_NAMES[l]).append(' ').append(v);
        }
        return b.isEmpty() ? "none" : b.toString();
    }

    /** One line for /antimatter terrain. */
    static String statsLine() {
        int d = from;
        String mode = ee.vance.antimatter.core.Config.farTerrainMode
                + ("auto".equals(ee.vance.antimatter.core.Config.farTerrainMode) ? (autoSimplified() ? " (simplified)" : " (full)") : "");
        String state = !Feature.FAR_TERRAIN.on() ? "full (switch off)" : !simplified() ? "full (mode " + mode + ")"
                : d > 0 ? "simplified beyond " + d + " chunks (mode " + mode + ")" : "full (render distance too short or fast compiler off)";
        return String.format(Locale.ROOT, "Distant terrain: %s, rules %s; %d sections built far now, %d far builds; quads left out by plants (%d blocks): %s; by caves: %s; far quads built: %s; swaps %d inward, %d outward",
                state, ruleNames(rules), farCount, COMPILES.get(), PLANT_BLOCKS.get(), perLayer(l -> SAVED.get(slot(0, l))),
                perLayer(l -> SAVED.get(slot(1, l))), perLayer(EMITTED::get), inward, outward);
    }
}
