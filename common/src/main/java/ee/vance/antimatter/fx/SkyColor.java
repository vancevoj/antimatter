package ee.vance.antimatter.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.util.CubicSampler;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.Set;

/**
 * Sky and fog colour ({@code render.skyColor}, T1). Every frame vanilla blurs the biome sky colour twice (the sky and
 * the fog's own sky term) and the biome fog colour once, each a 6x6x6 Gaussian over biome cells around the camera:
 * 216 biome lookups and 648 new vectors per blur, about 26 KB of garbage, so 3 to 600 MB a second at high frame rates
 * (the top allocation of the render thread).
 *
 * <p>Here the blur runs on plain doubles with exactly vanilla's arithmetic in vanilla's order (the kernel weights, the
 * running sum of weights, each colour times its weight added to the running colour, one scale by the reciprocal at
 * the end), so the result is bit-identical. The 216 biome colours of a blur depend only on its cell (the integer part
 * of the sample position) and on the client's chunk data, so they are kept until the cell changes or the client's chunk
 * cache loads, drops or rewrites a chunk or its biomes or moves its view; a blur asked again with the very same
 * position (the second sky blur of a frame, or every blur while the camera stands still) returns the kept result.
 * If another mod controls chunk access, read every colour again and reuse a blur only if all 216 still match.
 * Fog colours of the three vanilla dimension effects are transformed inline (same float factors); any other effects
 * class (a mod dimension) gets vanilla's own blur.
 *
 * <p>Compare the first and every 256th blur of each kind with the original sampler bit for bit. Any mismatch turns
 * the feature off for the session. Sky and fog can step aside separately for hooks outside the shared sampler,
 * biome lookups and invalidation path.
 */
public final class SkyColor {
    private static final double[] K = {0.0, 1.0, 4.0, 6.0, 4.0, 1.0, 0.0};
    private static final int CHECK_EVERY = Math.max(1, 256);

    public static long blurs;
    public static long memoHits;
    public static long cellHits;
    public static long cellFills;
    public static long verified;
    public static long mismatches;
    private static int ready;
    private static boolean liveBiomes;
    private static long liveHits;
    /** Bumped on every client chunk cache change that can change a biome lookup (render thread). */
    private static int version;

    /** One kind of blur: its kept colours and its last result. */
    private static final class Kind {
        final String name;
        boolean allowed;
        // The manager's source is the whole client level. Keep only its identity across frames.
        WeakReference<BiomeManager> manager = new WeakReference<>(null);
        int cellVersion = -1;
        int ci;
        int cj;
        int ck;
        final int[] colours = new int[216];
        /** The colours as vanilla's fetcher turns them into numbers (Vec3.fromRGB24), per channel; valid for tableVersion. */
        final double[] red = new double[216];
        final double[] green = new double[216];
        final double[] blue = new double[216];
        int tableFill = -1;
        int fills;
        // last result
        int memoVersion = -1;
        double mx;
        double my;
        double mz;
        int memoMode;
        double mfx;
        double mfy;
        double mfz;
        Vec3 memo;
        int calls;

        Kind(String name) {
            this.name = name;
        }
    }

    private static final Kind SKY = new Kind("sky");
    private static final Kind FOG = new Kind("fog");

    private SkyColor() {
    }

    /** ClientChunkCache: a chunk or its biomes were loaded, dropped or rewritten, or the view moved. */
    public static void chunksChanged() {
        version++;
    }

    /** {@code ClientLevel.getSkyColor}'s blur of the biome sky colours. */
    public static Vec3 sky(ClientLevel level, Vec3 vec, CubicSampler.Vec3Fetcher fetcher, Operation<Vec3> original) {
        if (!usable(SKY)) {
            return original.call(vec, fetcher);
        }
        try {
            return blur(SKY, level, vec, 0, 1.0, 1.0, 1.0, fetcher, original);
        } catch (Throwable t) {
            Guard.fail(Feature.SKY_COLOR, t);
            return original.call(vec, fetcher);
        }
    }

    /**
     * {@code FogRenderer.setupColor}'s blur of the biome fog colours, each through
     * {@code effects.getBrightnessDependentFogColor(colour, brightness)}.
     */
    public static Vec3 fog(ClientLevel level, float partialTicks, Vec3 vec, CubicSampler.Vec3Fetcher fetcher, Operation<Vec3> original) {
        if (!usable(FOG)) {
            return original.call(vec, fetcher);
        }
        try {
            DimensionSpecialEffects effects = level.effects();
            Class<?> c = effects.getClass();
            // vanilla's lambda: brightness = clamp(cos(timeOfDay * 2 pi) * 2 + 0.5, 0, 1), the same float expression
            float b = Mth.clamp(Mth.cos(level.getTimeOfDay(partialTicks) * (float) (Math.PI * 2)) * 2.0F + 0.5F, 0.0F, 1.0F);
            if (c == DimensionSpecialEffects.OverworldEffects.class) {
                return blur(FOG, level, vec, 1, b * 0.94F + 0.06F, b * 0.94F + 0.06F, b * 0.91F + 0.09F, fetcher, original);
            } else if (c == DimensionSpecialEffects.NetherEffects.class) {
                return blur(FOG, level, vec, 2, 1.0, 1.0, 1.0, fetcher, original);
            } else if (c == DimensionSpecialEffects.EndEffects.class) {
                return blur(FOG, level, vec, 3, 0.15F, 0.15F, 0.15F, fetcher, original);
            }
            return original.call(vec, fetcher);
        } catch (Throwable t) {
            Guard.fail(Feature.SKY_COLOR, t);
            return original.call(vec, fetcher);
        }
    }

    private static boolean usable(Kind kind) {
        if (!Feature.SKY_COLOR.on() || !RenderSystem.isOnRenderThread()) {
            return false;
        }
        if (ready == 0) {
            try {
                checkHooks();
            } catch (Throwable t) {
                Guard.fail(Feature.SKY_COLOR, t);
                return false;
            }
        }
        return kind.allowed;
    }

    /**
     * The blur, vanilla's arithmetic on doubles. {@code mode} 0 sky colours, 1 to 3 fog colours times the given factors
     * (1 overworld, 2 nether: factors 1 but no multiply, 3 end), as vanilla's fetchers return them.
     */
    private static Vec3 blur(Kind k, ClientLevel level, Vec3 vec, int mode, double fx, double fy, double fz,
                             CubicSampler.Vec3Fetcher fetcher, Operation<Vec3> original) {
        blurs++;
        BiomeManager manager = level.getBiomeManager();
        double x = vec.x();
        double y = vec.y();
        double z = vec.z();
        boolean sameManager = k.manager.refersTo(manager);
        boolean check = ++k.calls == 1 || k.calls % CHECK_EVERY == 0;
        Vec3 out;
        boolean sameInputs = k.memo != null && k.memoVersion == version && sameManager && k.memoMode == mode
                && same(x, k.mx) && same(y, k.my) && same(z, k.mz) && same(fx, k.mfx) && same(fy, k.mfy) && same(fz, k.mfz);
        if (sameInputs && !liveBiomes) {
            memoHits++;
            out = k.memo;
        } else {
            int i = Mth.floor(x);
            int j = Mth.floor(y);
            int kk = Mth.floor(z);
            boolean sameColours = false;
            if (liveBiomes || k.cellVersion != version || !sameManager || k.ci != i || k.cj != j || k.ck != kk) {
                sameColours = fill(k, manager, i, j, kk, mode == 0);
                if (!sameColours) {
                    k.fills++;
                }
                k.cellVersion = version;
                if (!sameManager) {
                    k.manager = new WeakReference<>(manager);
                }
                k.ci = i;
                k.cj = j;
                k.ck = kk;
                cellFills++;
            } else {
                cellHits++;
            }
            if (sameInputs && sameColours) {
                liveHits++;
                out = k.memo;
            } else {
                if (Feature.SKY_TABLE.on()) {
                    if (k.tableFill != k.fills) {
                        table(k);
                    }
                    tableBlurs++;
                    out = blurTable(k.red, k.green, k.blue, x, y, z, i, j, kk, mode, fx, fy, fz);
                } else {
                    out = blurColours(k.colours, x, y, z, i, j, kk, mode, fx, fy, fz);
                }
                k.memo = out;
                k.memoVersion = version;
                k.mx = x;
                k.my = y;
                k.mz = z;
                k.memoMode = mode;
                k.mfx = fx;
                k.mfy = fy;
                k.mfz = fz;
            }
        }
        if (check) {
            Vec3 ref = original.call(vec, fetcher);
            verified++;
            if (Double.doubleToRawLongBits(ref.x) != Double.doubleToRawLongBits(out.x) || Double.doubleToRawLongBits(ref.y) != Double.doubleToRawLongBits(out.y)
                    || Double.doubleToRawLongBits(ref.z) != Double.doubleToRawLongBits(out.z)) {
                mismatches++;
                Guard.disable(Feature.SKY_COLOR, "a " + k.name + " colour differs from vanilla's (" + out + " against " + ref + ")");
                k.memo = null;
                return ref;
            }
        }
        return out;
    }

    /**
     * Vanilla's {@code CubicSampler.gaussianSampleVec3} on doubles over 216 packed colours in vanilla's fetch order, each
     * colour as vanilla's fetcher returns it ({@code Vec3.fromRGB24}, then for fog modes 1 and 3 the dimension's
     * factors). Bit-identical to the original (same operations in the same order; Java doubles are strict).
     */
    static Vec3 blurColours(int[] col, double x, double y, double z, int i, int j, int kk, int mode, double fx, double fy, double fz) {
        double d0 = x - (double) i;
        double d1 = y - (double) j;
        double d2 = z - (double) kk;
        double d3 = 0.0;
        double vx = 0.0;
        double vy = 0.0;
        double vz = 0.0;
        int n = 0;
        for (int l = 0; l < 6; l++) {
            double d4 = Mth.lerp(d0, K[l + 1], K[l]);
            for (int j1 = 0; j1 < 6; j1++) {
                double d5 = Mth.lerp(d1, K[j1 + 1], K[j1]);
                for (int l1 = 0; l1 < 6; l1++) {
                    double d6 = Mth.lerp(d2, K[l1 + 1], K[l1]);
                    double d7 = d4 * d5 * d6;
                    d3 += d7;
                    int c = col[n++];
                    // Vec3.fromRGB24
                    double cx = (double) (c >> 16 & 0xFF) / 255.0;
                    double cy = (double) (c >> 8 & 0xFF) / 255.0;
                    double cz = (double) (c & 0xFF) / 255.0;
                    if (mode == 1 || mode == 3) {
                        // OverworldEffects: multiply by the three float factors; EndEffects: scale(0.15F)
                        cx = cx * fx;
                        cy = cy * fy;
                        cz = cz * fz;
                    }
                    // vec3.add(colour.scale(d7))
                    vx = vx + cx * d7;
                    vy = vy + cy * d7;
                    vz = vz + cz * d7;
                }
            }
        }
        // vec3.scale(1.0 / d3)
        double f = 1.0 / d3;
        return new Vec3(vx * f, vy * f, vz * f);
    }

    /** Render thread only (the blur runs there). */
    private static final double[] W6 = new double[6];
    public static long tableBlurs;
    public static long tableFills;

    /** Vanilla's Vec3.fromRGB24 for each of the 216 colours, once per changed set of colours. */
    private static void table(Kind k) {
        int[] col = k.colours;
        for (int n = 0; n < 216; n++) {
            int c = col[n];
            k.red[n] = (double) (c >> 16 & 0xFF) / 255.0;
            k.green[n] = (double) (c >> 8 & 0xFF) / 255.0;
            k.blue[n] = (double) (c & 0xFF) / 255.0;
        }
        k.tableFill = k.fills;
        tableFills++;
    }

    /**
     * {@link #blurColours} with the colours already as numbers and the kernel weights of each axis computed once: every
     * value and every operation on the running sums is the same and in the same order (d4 * d5 * d6 is evaluated as
     * (d4 * d5) * d6 in Java, so the product of the outer two is the same double), so the result is bit-identical.
     */
    static Vec3 blurTable(double[] red, double[] green, double[] blue, double x, double y, double z, int i, int j, int kk,
                          int mode, double fx, double fy, double fz) {
        double d0 = x - (double) i;
        double d1 = y - (double) j;
        double d2 = z - (double) kk;
        double[] w6 = W6;
        for (int l1 = 0; l1 < 6; l1++) {
            w6[l1] = Mth.lerp(d2, K[l1 + 1], K[l1]);
        }
        boolean scaled = mode == 1 || mode == 3;
        double d3 = 0.0;
        double vx = 0.0;
        double vy = 0.0;
        double vz = 0.0;
        int n = 0;
        for (int l = 0; l < 6; l++) {
            double d4 = Mth.lerp(d0, K[l + 1], K[l]);
            for (int j1 = 0; j1 < 6; j1++) {
                double d45 = d4 * Mth.lerp(d1, K[j1 + 1], K[j1]);
                for (int l1 = 0; l1 < 6; l1++) {
                    double d7 = d45 * w6[l1];
                    d3 += d7;
                    double cx = red[n];
                    double cy = green[n];
                    double cz = blue[n];
                    n++;
                    if (scaled) {
                        cx = cx * fx;
                        cy = cy * fy;
                        cz = cz * fz;
                    }
                    vx = vx + cx * d7;
                    vy = vy + cy * d7;
                    vz = vz + cz * d7;
                }
            }
        }
        double f = 1.0 / d3;
        return new Vec3(vx * f, vy * f, vz * f);
    }

    private static boolean same(double a, double b) {
        return Double.doubleToRawLongBits(a) == Double.doubleToRawLongBits(b);
    }

    /** Read every biome in the original order, comparing all 216 packed colours while replacing them. */
    private static boolean fill(Kind k, BiomeManager manager, int i, int j, int kk, boolean sky) {
        boolean unchanged = true;
        int n = 0;
        int[] col = k.colours;
        for (int l = 0; l < 6; l++) {
            int i1 = i - 2 + l;
            for (int j1 = 0; j1 < 6; j1++) {
                int k1 = j - 2 + j1;
                for (int l1 = 0; l1 < 6; l1++) {
                    int i2 = kk - 2 + l1;
                    var biome = manager.getNoiseBiomeAtQuart(i1, k1, i2).value();
                    int colour = sky ? biome.getSkyColor() : biome.getFogColor();
                    unchanged &= col[n] == colour;
                    col[n++] = colour;
                }
            }
        }
        return unchanged;
    }

    private static synchronized void checkHooks() {
        if (ready != 0) {
            return;
        }
        String shared = sharedBlocker();
        if (shared != null) {
            ready = -1;
            Guard.disable(Feature.SKY_COLOR, "another mod changes biome sampling (" + shared + ")");
            return;
        }
        // A dynamic chunk source may map the same coordinates to different data without a packet. Keep
        // those lookups, including their side effects. Only the vector math and temporary objects go away.
        String source = Foreign.touchingAny(Set.of("getChunk", "replaceWithPacketData", "drop", "replaceBiomes", "updateViewCenter", "updateViewRadius"),
                "net.minecraft.client.multiplayer.ClientChunkCache", "net.minecraft.client.multiplayer.ClientLevel", "net.minecraft.world.level.Level");
        liveBiomes = source != null;
        if (liveBiomes) {
            Log.info("Biome colours: reading every biome through the live chunk source (" + source + ")");
        }
        String sky = skyBlocker();
        String fog = fogBlocker();
        SKY.allowed = sky == null;
        FOG.allowed = fog == null;
        ready = 1;
        if (!SKY.allowed && !FOG.allowed) {
            Guard.disable(Feature.SKY_COLOR, "other hooks on both sky (" + sky + ") and fog (" + fog + ")");
        } else if (!SKY.allowed) {
            Log.info("Biome colours: optimizing fog only, sky changed by " + sky);
        } else if (!FOG.allowed) {
            Log.info("Biome colours: optimizing sky only, fog changed by " + fog);
        }
    }

    private static String sharedBlocker() {
        String own = Foreign.touchingAny(Set.of("getNoiseBiome", "getUncachedNoiseBiome", "getBiomeManager"),
                "net.minecraft.client.multiplayer.ClientLevel", "net.minecraft.world.level.Level", "net.minecraft.world.level.LevelReader");
        if (own == null) {
            own = Foreign.touchingAny(Set.of(), "net.minecraft.util.CubicSampler");
        }
        if (own == null) {
            own = Foreign.touchingAny(Set.of("getNoiseBiomeAtQuart"), "net.minecraft.world.level.biome.BiomeManager");
        }
        if (own == null) {
            own = Foreign.touchingAny(Set.of("getNoiseBiome"), "net.minecraft.world.level.chunk.ChunkAccess", "net.minecraft.world.level.chunk.LevelChunk",
                    "net.minecraft.world.level.chunk.LevelChunkSection");
        }
        return own;
    }

    private static String skyBlocker() {
        String own = Foreign.touchingAny(Set.of("getSkyColor", "lambda$getSkyColor$12"),
                "net.minecraft.client.multiplayer.ClientLevel", "net.minecraft.world.level.Level", "net.minecraft.world.level.LevelReader");
        return own != null ? own : Foreign.touchingAny(Set.of("getSkyColor"),
                "net.minecraft.world.level.biome.Biome", "net.minecraft.world.level.biome.BiomeSpecialEffects");
    }

    private static String fogBlocker() {
        for (ForeignPatches.Hit h : ForeignPatches.hits("net.minecraft.client.renderer.FogRenderer", Set.of("setupColor", "lambda$setupColor$0"))) {
            if (!cameraFluidOnly(h)) {
                return h.mixin() + "." + h.handler() + " (" + h.kind() + " " + h.at() + " " + h.target() + ")";
            }
        }
        String own = Foreign.touchingAny(Set.of("effects", "getTimeOfDay"),
                "net.minecraft.client.multiplayer.ClientLevel", "net.minecraft.world.level.Level", "net.minecraft.world.level.LevelReader");
        if (own == null) {
            own = Foreign.touchingAny(Set.of("getFogColor"), "net.minecraft.world.level.biome.Biome", "net.minecraft.world.level.biome.BiomeSpecialEffects");
        }
        if (own == null) {
            own = Foreign.touchingAny(Set.of("getBrightnessDependentFogColor"), "net.minecraft.client.renderer.DimensionSpecialEffects",
                    "net.minecraft.client.renderer.DimensionSpecialEffects$OverworldEffects", "net.minecraft.client.renderer.DimensionSpecialEffects$NetherEffects",
                    "net.minecraft.client.renderer.DimensionSpecialEffects$EndEffects");
        }
        return own;
    }

    /**
     * setupColor asks what surrounds the camera before choosing a branch. A replacement of that query
     * still runs and still selects the branch. We only wrap the later Gaussian call if the game reaches it.
     */
    static boolean cameraFluidOnly(ForeignPatches.Hit hit) {
        return !hit.cancellable() && hit.at().equals("INVOKE")
                && hit.target().equals("Lnet/minecraft/client/Camera;getFluidInCamera()Lnet/minecraft/world/level/material/FogType;")
                && hit.desc().endsWith(")Lnet/minecraft/world/level/material/FogType;")
                && (hit.kind().equals("WrapOperation") || hit.kind().equals("Redirect") || hit.kind().equals("ModifyExpressionValue"));
    }

    public static String stats() {
        return String.format(Locale.ROOT, "sky and fog colour %s: %d blurs, %d same position (kept result), %d same cell (kept colours), %d cells read; %d checked against vanilla, %d differed (%d sky, %d fog calls, %d live results reused)",
                Feature.SKY_COLOR.on() ? "on" : "off", blurs, memoHits, cellHits, cellFills, verified, mismatches, SKY.calls, FOG.calls, liveHits);
    }
}
