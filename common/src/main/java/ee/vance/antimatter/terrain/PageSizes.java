package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * terrain.regions: the first size of each shared page (and of its own index arena) from what earlier sessions at this
 * render distance came to use, so the store does not reach its working size by doubling while the world loads (a GPU
 * copy of the whole page each time: 36 grows copying 353 MB in one 4060 flight).
 *
 * <p>The peak live data of every pool is sampled while the game runs (Pages.maintain, render thread) and
 * kept in {@code config/antimatter-store-sizes.properties} per render distance, layer, stream and vertex size, never
 * lowered. A new page starts at a quarter more than that peak; with no record for this render distance the nearest
 * recorded one is scaled by the area of the view. Where sections live in a page and what is drawn are unchanged: only
 * how often the page is copied to a bigger one.
 */
final class PageSizes {
    private static final String FILE = "antimatter-store-sizes.properties";
    private static Properties props;
    private static boolean dirty;
    private static long savedAt;
    private static volatile boolean saving;

    private PageSizes() {
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    private static Properties props() {
        if (props == null) {
            props = new Properties();
            try {
                Path f = file();
                if (Files.isRegularFile(f)) {
                    try (Reader r = Files.newBufferedReader(f)) {
                        props.load(r);
                    }
                }
            } catch (Throwable t) {
                Log.warn("Terrain: page size records not readable (" + t + "), pages start at their fixed size");
                props = new Properties();
            }
        }
        return props;
    }

    private static int renderDistance() {
        try {
            return Minecraft.getInstance().options.getEffectiveRenderDistance();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String key(int rd, int layer, int stream, int stride, String what) {
        return "rd" + rd + ".l" + layer + ".s" + stream + ".b" + stride + "." + what;
    }

    /** Units (vertices or indices) a new page of this pool should start with: 0 = no record. */
    static long units(int layer, int stream, int stride, String what) {
        int rd = renderDistance();
        if (rd <= 0) {
            return 0;
        }
        Properties p = props();
        long u = parse(p.getProperty(key(rd, layer, stream, stride, what)));
        if (u > 0) {
            return u + u / 4;
        }
        // the nearest render distance with a record, scaled by the area of the view
        int best = -1;
        long bestU = 0;
        for (int r = 2; r <= 64; r++) {
            long v = parse(p.getProperty(key(r, layer, stream, stride, what)));
            if (v > 0 && (best < 0 || Math.abs(r - rd) < Math.abs(best - rd))) {
                best = r;
                bestU = v;
            }
        }
        if (best < 0) {
            return 0;
        }
        double scale = Math.pow((2.0 * rd + 1) / (2.0 * best + 1), 2);
        return (long) (bestU * scale * 1.25);
    }

    private static long parse(String s) {
        if (s == null) {
            return 0;
        }
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Peaks already recorded, per render distance, layer, stream, vertex size and kind (no key strings per sample). */
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap SEEN = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();

    /** Render thread (Pages.maintain): a pool holds this much live data now. */
    static void observe(int layer, int stream, int stride, long vertexUnits, long indexUnits) {
        int rd = renderDistance();
        if (rd <= 0) {
            return;
        }
        long id = ((long) rd << 40) | ((long) layer << 24) | ((long) stream << 16) | stride;
        if (vertexUnits > SEEN.get(id << 1)) {
            SEEN.put(id << 1, vertexUnits);
            dirty |= raise(props(), key(rd, layer, stream, stride, "v"), vertexUnits);
        }
        if (indexUnits > SEEN.get((id << 1) | 1)) {
            SEEN.put((id << 1) | 1, indexUnits);
            dirty |= raise(props(), key(rd, layer, stream, stride, "i"), indexUnits);
        }
    }

    private static boolean raise(Properties p, String k, long v) {
        if (v <= 0 || v <= parse(p.getProperty(k))) {
            return false;
        }
        p.setProperty(k, Long.toString(v));
        return true;
    }

    /** Render thread, now and then: new peaks go to the file on a background thread (at most every 10 s). */
    static void saveSoon() {
        long now = System.nanoTime();
        if (!dirty || saving || now - savedAt < 10_000_000_000L) {
            return;
        }
        dirty = false;
        savedAt = now;
        Properties copy = new Properties();
        copy.putAll(props);
        saving = true;
        Thread t = new Thread(() -> {
            try {
                Path f = file();
                Path tmp = f.resolveSibling(FILE + ".tmp");
                try (Writer w = Files.newBufferedWriter(tmp)) {
                    copy.store(w, "Antimatter: peak live data of the terrain store's pages per render distance (vertices, indices)");
                }
                Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (Throwable e) {
                Log.warn("Terrain: page size records not saved (" + e + ")");
            } finally {
                saving = false;
            }
        }, "Antimatter page sizes");
        t.setDaemon(true);
        t.start();
    }
}
