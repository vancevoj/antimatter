package ee.vance.antimatter.scale;

import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.HardwareDefaults;
import ee.vance.antimatter.machine.Machine;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Shadow quality of shader packs (shaders.shadowQuality): the shadow map resolution as a percent of the pack's
 * shadowMapResolution and a cap in blocks on its shadowDistance. The add-on applies it to OptiFine format packs when it
 * builds a pack. Resolved like the render scale: the player's value, then Auto (a Benchmark
 * measurement for this renderer, then the hardware table in {@link HardwareDefaults#autoShadow}). Off in safe mode.
 */
public final class ShadowQuality {
    private static final String FILE = "antimatter-shadowquality.properties";

    private static ShaderBridge.ShadowQuality cached;
    private static String cachedMode;
    private static String cachedRenderer;
    private static int version;
    private static int cachedVersion = -1;

    private static Properties measured;
    private static String measuredKey;

    private ShadowQuality() {
    }

    /** The shadow quality for this device now. Cached; cheap enough to ask every frame. */
    public static synchronized ShaderBridge.ShadowQuality current() {
        String mode = Config.shadowQualityMode;
        String renderer = Machine.glRenderer;
        if (cached != null && mode.equals(cachedMode) && version == cachedVersion
                && (renderer == null ? cachedRenderer == null : renderer.equals(cachedRenderer))) {
            return cached;
        }
        int[] m = measured();
        HardwareDefaults.GpuClass gpu = HardwareDefaults.qualityClass(Machine.gpuKind, Machine.glVendor, renderer, Machine.vramKb);
        cached = resolve(Config.safeMode(), mode, m, HardwareDefaults.autoShadow(gpu), RenderScale.deviceReason());
        cachedMode = mode;
        cachedRenderer = renderer;
        cachedVersion = version;
        return cached;
    }

    /**
     * The resolution order, free of game state: safe mode, the player's mode, then Auto from a
     * measured {percent, distance} (null: none) or the hardware table with its reason.
     */
    static ShaderBridge.ShadowQuality resolve(boolean safe, String mode, int[] measured, int[] table,
                                              String tableReason) {
        if (safe) return new ShaderBridge.ShadowQuality("off", 100, 0, "safe mode");
        if (!"auto".equals(mode)) return level(mode, "chosen in Video Settings");
        String why = "";
        if (measured != null) {
            return new ShaderBridge.ShadowQuality("auto", clampPercent(measured[0]), Math.max(0, measured[1]),
                    why + "measured by the Benchmark");
        }
        return new ShaderBridge.ShadowQuality("auto", clampPercent(table[0]), Math.max(0, table[1]), why + tableReason);
    }

    private static ShaderBridge.ShadowQuality level(String mode, String reason) {
        return switch (mode) {
            case "75" -> new ShaderBridge.ShadowQuality("75", 75, HardwareDefaults.SHADOW_75_DISTANCE, reason);
            case "50" -> new ShaderBridge.ShadowQuality("50", 50, HardwareDefaults.SHADOW_50_DISTANCE, reason);
            default -> new ShaderBridge.ShadowQuality("off", 100, 0, reason);
        };
    }

    static int clampPercent(int p) {
        return Math.max(25, Math.min(100, p));
    }

    /** For /antimatter scale. */
    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        ShaderBridge.ShadowQuality q = current();
        out.add("Shadow quality: " + describe(q));
        out.add("Setting: " + Config.shadowQualityMode);
        return out;
    }

    /** "auto 50% 64 blocks (integrated graphics, mid class)". */
    public static String describe(ShaderBridge.ShadowQuality q) {
        return q.mode() + " " + q.resolution() + "% " + (q.distance() > 0 ? q.distance() + " blocks" : "pack distance")
                + " (" + q.reason() + ")";
    }

    // ---------------------------------------------------------------- Benchmark measurements

    /** A measured {percent, distance} for this renderer, or null. */
    private static int[] measured() {
        String key = Machine.glRenderer;
        if (key == null || key.equals("?")) return null;
        Properties p = measuredFile();
        if (p == null) return null;
        try {
            int pct = Integer.parseInt(p.getProperty(key + ".percent", "0").trim());
            int dist = Integer.parseInt(p.getProperty(key + ".distance", "0").trim());
            return pct <= 0 ? null : new int[]{clampPercent(pct), Math.max(0, dist)};
        } catch (NumberFormatException bad) {
            return null;
        }
    }

    private static Properties measuredFile() {
        if (measured != null && Machine.glRenderer != null && Machine.glRenderer.equals(measuredKey)) return measured;
        Path dir = Config.dir();
        if (dir == null) return null;
        measuredKey = Machine.glRenderer;
        measured = new Properties();
        Path file = dir.resolve(FILE);
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file)) {
                measured.load(r);
            } catch (IOException | IllegalArgumentException e) {
                Log.warn("Could not read " + file + ": " + e);
            }
        }
        return measured;
    }

    /**
     * Benchmark: store the shadow quality it measured for this renderer (resolution percent, 100 = the pack's; distance
     * cap in blocks, 0 = the pack's). Auto prefers it over the hardware table; a value the player chose wins.
     */
    public static synchronized void storeMeasured(int percent, int distance) {
        String key = Machine.glRenderer;
        if (key == null || key.equals("?")) return;
        Properties p = measuredFile();
        Path dir = Config.dir();
        if (p == null || dir == null) return;
        p.setProperty(key + ".percent", Integer.toString(clampPercent(percent)));
        p.setProperty(key + ".distance", Integer.toString(Math.max(0, distance)));
        p.setProperty(key + ".driver", String.valueOf(Machine.glVersion));
        p.setProperty(key + ".date", java.time.LocalDate.now().toString());
        Path file = dir.resolve(FILE);
        try (Writer w = Files.newBufferedWriter(file)) {
            p.store(w, "Antimatter shadow quality measured by the Benchmark, per graphics renderer");
        } catch (IOException e) {
            Log.warn("Could not write " + file + ": " + e);
        }
        version++;
        Log.info("Shadow quality: Benchmark measured " + clampPercent(percent) + "% resolution, "
                + (distance > 0 ? distance + " blocks" : "pack distance") + " for " + key);
    }
}
