package ee.vance.antimatter.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;

import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Weather columns ({@code render.weatherCache}, T0). Rain and snow are drawn column by column around the camera every
 * frame, and each column asks for its biome ({@code BiomeManager.getBiome}: eight seeded hash distances to pick one of
 * eight noise cells) and for the precipitation at its height (a temperature with noise). Which noise cell a position
 * picks depends only on the level's biome zoom seed and the position, so it is recorded once per position from
 * vanilla's own call and the biome is then read from that cell through the same source every frame (a chunk lookup:
 * loaded, unloaded and changed biomes are all seen). The precipitation of a biome at a position is a pure function of
 * the two, so it is kept per biome and position. Both tables start over for a new level.
 */
public final class WeatherCache {
    public static long cellHits;
    public static long cellRecorded;
    public static long precipHits;
    public static long precipComputed;
    private static int ready;
    private static BiomeManager manager;
    private static BiomeManager.NoiseBiomeSource source;
    private static final Long2LongOpenHashMap CELLS = new Long2LongOpenHashMap();
    private static final IdentityHashMap<Biome, Long2ByteOpenHashMap> PRECIP = new IdentityHashMap<>();
    private static final Biome.Precipitation[] P = Biome.Precipitation.values();
    private static final int MAX = 16384;
    // set while vanilla's getBiome runs for a position we record
    private static boolean recording;
    /** Which of the three taps ran during the recorded call (all three: 7). */
    private static int recBits;
    private static BiomeManager.NoiseBiomeSource recSource;
    private static int recX;
    private static int recY;
    private static int recZ;

    private WeatherCache() {
    }

    static {
        CELLS.defaultReturnValue(Long.MIN_VALUE);
    }

    /**
     * Called from inside {@code BiomeManager.getBiome}, one coordinate of the cell it picked at a time, right before its
     * {@code getNoiseBiome} call (in whatever order the three taps run; all three run before the call returns). Kept only
     * while recording on the render thread; world generation and meshing threads share this code and pay one static
     * read each.
     */
    public static void recordX(int x) {
        if (recording && RenderSystem.isOnRenderThread()) {
            recX = x;
            recBits |= 1;
        }
    }

    public static void recordY(int y) {
        if (recording && RenderSystem.isOnRenderThread()) {
            recY = y;
            recBits |= 2;
        }
    }

    /** Whether a tap could keep anything now (one static read; the accessor call is skipped otherwise). */
    public static boolean recordingNow() {
        return recording;
    }

    public static void recordZ(int z, BiomeManager.NoiseBiomeSource src) {
        if (recording && RenderSystem.isOnRenderThread()) { // the server thread shares this code: never its calls
            recSource = src;
            recZ = z;
            recBits |= 4;
        }
    }

    /** {@code level.getBiome(pos)} as vanilla computes it. */
    public static Holder<Biome> biome(Level level, BlockPos pos, Supplier<Holder<Biome>> vanilla) {
        if (!Feature.WEATHER_CACHE.on() || !RenderSystem.isOnRenderThread() || (ready <= 0 && !ready())) {
            return vanilla.get();
        }
        BiomeManager m = level.getBiomeManager();
        if (m != manager) {
            manager = m;
            source = null;
            CELLS.clear();
            PRECIP.clear();
        }
        long key = pos.asLong();
        long cell = CELLS.get(key);
        if (cell != Long.MIN_VALUE && source != null) {
            cellHits++;
            Holder<Biome> h = source.getNoiseBiome(BlockPos.getX(cell), BlockPos.getY(cell), BlockPos.getZ(cell));
            if (checksLeft > 0) {
                check(h, vanilla.get());
            }
            return h;
        }
        recording = true;
        recBits = 0;
        Holder<Biome> h;
        try {
            h = vanilla.get();
        } finally {
            recording = false;
        }
        boolean recorded = recBits == 7;
        if (recorded && (source == null || source == recSource) && Math.abs(recY) < 2048 && Math.abs(recX) < 33554432 && Math.abs(recZ) < 33554432) {
            source = recSource;
            if (CELLS.size() >= MAX) {
                CELLS.clear();
            }
            CELLS.put(key, BlockPos.asLong(recX, recY, recZ));
            cellRecorded++;
        }
        return h;
    }

    /** {@code biome.getPrecipitationAt(pos)}: a pure function of the biome and the position. */
    public static Biome.Precipitation precipitation(Biome biome, BlockPos pos, Supplier<Biome.Precipitation> vanilla) {
        if (!Feature.WEATHER_CACHE.on() || !RenderSystem.isOnRenderThread() || (ready <= 0 && !ready())) {
            return vanilla.get();
        }
        Long2ByteOpenHashMap m = PRECIP.get(biome);
        if (m == null) {
            if (PRECIP.size() > 64) {
                PRECIP.clear();
            }
            m = new Long2ByteOpenHashMap();
            m.defaultReturnValue((byte) -1);
            PRECIP.put(biome, m);
        }
        long key = pos.asLong();
        byte v = m.get(key);
        if (v >= 0) {
            precipHits++;
            return P[v];
        }
        Biome.Precipitation p = vanilla.get();
        if (m.size() >= MAX) {
            m.clear();
        }
        m.put(key, (byte) p.ordinal());
        precipComputed++;
        return p;
    }

    private static int checksLeft = 512;
    public static long verified;
    public static long mismatches;

    private static void check(Holder<Biome> ours, Holder<Biome> ref) {
        checksLeft--;
        verified++;
        if (ours != ref) {
            mismatches++;
            Guard.disable(Feature.WEATHER_CACHE, "a weather column's biome differs from vanilla's");
        } else if (checksLeft == 0) {
            ee.vance.antimatter.core.Log.info("Weather columns: first 512 kept biome cells matched vanilla");
        }
    }

    private static synchronized boolean ready() {
        if (ready != 0) {
            return ready > 0;
        }
        String own = Foreign.touchingAny(Set.of("getBiome", "getFiddledDistance", "getFiddle"), "net.minecraft.world.level.biome.BiomeManager");
        if (own == null) {
            own = Foreign.touchingAny(Set.of("getPrecipitationAt", "getTemperature", "getHeightAdjustedTemperature", "coldEnoughToSnow", "warmEnoughToRain",
                    "hasPrecipitation"), "net.minecraft.world.level.biome.Biome");
        }
        if (own == null) {
            own = Foreign.touchingAny(Set.of("getBiome", "getBiomeManager"), "net.minecraft.world.level.LevelReader", "net.minecraft.world.level.Level",
                    "net.minecraft.client.multiplayer.ClientLevel");
        }
        if (own != null) {
            ready = -1;
            Guard.disable(Feature.WEATHER_CACHE, "another mod changes biome lookups (" + own + ")");
            return false;
        }
        ready = 1;
        return true;
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "weather columns %s: %d biome reads from kept cells, %d recorded; precipitation %d kept, %d computed; %d checked against vanilla, %d differed",
                Feature.WEATHER_CACHE.on() ? "on" : "off", cellHits, cellRecorded, precipHits, precipComputed, verified, mismatches);
    }
}
