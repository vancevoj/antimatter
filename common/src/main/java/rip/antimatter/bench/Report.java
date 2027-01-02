package rip.antimatter.bench;

import rip.antimatter.early.*;
import rip.antimatter.visual.Effects;
import net.minecraft.client.settings.GameSettings;
import org.lwjgl.opengl.GL11;
import com.google.gson.GsonBuilder;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;

/** What the site may be sent, in the form it knows since the first benchmark. A fixed list of fields: no log, no names of worlds or folders, nobody's account. */
final class Report {
    private final Map<String, Object> fields = new TreeMap<>();
    private final List<Map<String, Object>> laps = new ArrayList<>(), shaderLaps = new ArrayList<>(), tests = new ArrayList<>();

    /** Names of hardware and drivers come from outside: nothing that looks like a path or an address gets through. */
    static String label(String v) {
        if (v == null) return "unknown";
        v = v.replaceAll("(?i) +@ +(?=[0-9.]+ *[gm]hz)", " ");
        if (v.trim().isEmpty() || v.length() > 160 || v.contains("@") || v.contains("\\") || v.contains(":/") || v.startsWith("/") || v.matches(".*(?:^|\\s)/[^ ]+/.*")) return "unknown";
        String safe = v.replaceAll("[^a-zA-Z0-9 _.,+()/:#-]", "").trim();
        return safe.isEmpty() ? "unknown" : safe;
    }

    static String version(String mod) {
        Edition.identify();
        return label(Edition.versions.getOrDefault(mod, "none"));
    }

    static String loader() {
        return Edition.forge ? "forge" : "none";
    }

    private static Map<String, Boolean> choices(boolean recommended) {
        Map<String, Boolean> out = new TreeMap<>();
        for (String key : new String[]{"threads.limitWorkers", "terrain.directSolids", "terrain.longerReuse", "gc.g1Room"}) {
            Feature f = Feature.byId(key);
            out.put(key, f != null && (recommended ? f.normally : f.on()));
        }
        return out;
    }

    private static Map<String, Integer> changed(Minecraft mc) {
        DeviceTable t = Goals.table();
        GameSettings o = mc.gameSettings;
        Map<String, Integer> out = new TreeMap<>();
        if (o.renderDistanceChunks != t.renderDistance()) out.put("renderDistance", o.renderDistanceChunks);
        if ((o.fancyGraphics ? 1 : 0) != t.graphics()) out.put("graphics", o.fancyGraphics ? 1 : 0);
        int clouds = !o.clouds ? 0 : rip.antimatter.early.GameOptions.fancyClouds(o.fancyGraphics) ? 2 : 1;
        if (clouds != t.clouds()) out.put("clouds", clouds);
        if (o.particleSetting != t.particles()) out.put("particles", o.particleSetting);
        if (o.mipmapLevels != t.mipmapLevels()) out.put("mipmapLevels", o.mipmapLevels);
        int range = (int) Math.round(Effects.distance(100));
        if (range != t.entityDistance()) out.put("entityDistance", range);
        if (Effects.radius() != t.biomeBlend()) out.put("biomeBlend", Effects.radius());
        return out;
    }

    Report(Minecraft mc, String cpu) {
        fields.put("schema", "antimatter-lab/1");
        fields.put("mode", "flight-v1");
        fields.put("flightRevision", 2);
        fields.put("core", version("antimatter"));
        fields.put("minecraft", label(BenchGame.version()));
        fields.put("neoforge", version("neoforge"));
        fields.put("loader", loader());
        fields.put("shaderVersion", version("antimatter_shaders"));
        fields.put("java", Integer.parseInt(System.getProperty("java.specification.version", "1.8").replace("1.", "")));
        fields.put("os", label(System.getProperty("os.name")));
        fields.put("cpu", label(cpu));
        fields.put("threads", Runtime.getRuntime().availableProcessors());
        if (HardwareDefaults.totalRam() > 0) fields.put("ramMiB", HardwareDefaults.totalRam() >> 20);
        long free = freeRam();
        if (free > 0) fields.put("ramFreeMiB", free >> 20);
        fields.put("heapMiB", Runtime.getRuntime().maxMemory() >> 20);
        fields.put("gpu", label(GL11.glGetString(GL11.GL_RENDERER)));
        fields.put("graphics", HardwareDefaults.previewKind().name());
        fields.put("driver", label(BenchGame.driver()));
        fields.put("settings", choices(false));
        fields.put("recommended", choices(true));
        fields.put("heapHeadroomApplied", rip.antimatter.early.G1Room.status().contains("G1 requests"));
        List<String> ids = new ArrayList<>(Edition.versions.keySet());
        fields.put("modCount", ids.size());
        fields.put("mods", ids);
        fields.put("multiplayer", false);
        fields.put("width", mc.displayWidth);
        fields.put("height", mc.displayHeight);
        fields.put("distance", mc.gameSettings.renderDistanceChunks);
        fields.put("simulation", mc.gameSettings.renderDistanceChunks);
        fields.put("quality", BenchGame.quality(mc));
        fields.put("preset", Goals.selected());
        fields.put("shaders", false);
        fields.put("frameGeneration", false);
        fields.put("defaults", Goals.table().tier().name());
        fields.put("changed", changed(mc));
        fields.put("distantLand", GameOptions.flag("terrain.distantLand", false));
        fields.put("resourcePacks", mc.gameSettings.resourcePacks.size());
    }

    /** What the whole computer has left now: with next to nothing the system moves parts of the game to the disk, and frames wait for them. */
    private static long freeRam() {
        java.lang.management.OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
        return os instanceof com.sun.management.OperatingSystemMXBean
                ? ((com.sun.management.OperatingSystemMXBean) os).getFreePhysicalMemorySize() : 0;
    }

    /** The preset the settings are from, as its button is called. */
    String preset() {
        return rip.antimatter.early.Goal.name(fields.get("preset").toString());
    }

    void limits(BenchGame.Limits own, BenchGame.Limits now) {
        fields.put("vsync", now.vsync());
        fields.put("maxFps", now.maxFps());
        fields.put("playerVsync", own.vsync());
        fields.put("playerMaxFps", own.maxFps());
        fields.put("limitsForced", own.vsync() || own.maxFps() != 260);
    }

    void look(Minecraft mc) {
        if (mc.displayWidth != (int) fields.get("width") || mc.displayHeight != (int) fields.get("height")) fields.put("displayChanged", true);
    }

    /** What the whole program has used while a test ran. */
    static final class Load {
        private final long wall = System.nanoTime(), cpu = cpu(), count = gc(false), time = gc(true);

        private static long cpu() {
            try {
                if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean)
                    return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
            } catch (RuntimeException | LinkageError unsupported) {
                // the report does without it
            }
            return -1;
        }

        /** What the thread that asks has worked so far, below 0 if that is not known. */
        static long thread() {
            try {
                java.lang.management.ThreadMXBean threads = ManagementFactory.getThreadMXBean();
                return threads.isCurrentThreadCpuTimeSupported() ? threads.getCurrentThreadCpuTime() : -1;
            } catch (RuntimeException | LinkageError unsupported) {
                return -1;
            }
        }

        static long gc(boolean time) {
            long sum = 0;
            for (java.lang.management.GarbageCollectorMXBean g : ManagementFactory.getGarbageCollectorMXBeans()) sum += Math.max(0, time ? g.getCollectionTime() : g.getCollectionCount());
            return sum;
        }

        void into(Map<String, Object> row) {
            long w = Math.max(1, System.nanoTime() - wall), c = cpu();
            row.put("wallSeconds", Samples.round(w / 1e9));
            if (cpu >= 0 && c >= cpu) row.put("cpuCores", Samples.round((double) (c - cpu) / w));
            row.put("collections", gc(false) - count);
            row.put("gcMs", gc(true) - time);
        }
    }

    /** {@code phase}: the name the site knows for laps of the flight, or null. */
    void test(String name, String phase, boolean shaders, Samples s, Load load, Causes why, ModTime mods, long withPack) {
        Map<String, Object> row = s.values();
        load.into(row);
        row.putAll(why.values());
        row.put("settings", choices(false));
        if (phase != null) {
            Map<String, Object> lap = new TreeMap<>(row);
            lap.put("name", phase);
            (shaders ? shaderLaps : laps).add(lap);
        }
        mods.end();
        row.put("modTime", mods.values());
        row.put("name", name);
        row.put("shaders", shaders);
        tests.add(row);
    }

    /** What the player can do about a slow game, or null. */
    String advice(Minecraft mc) {
        return Advice.of(tests, Runtime.getRuntime().maxMemory() / 1073741824.0, HardwareDefaults.totalRam() / 1073741824.0, mc.gameSettings.renderDistanceChunks, Report::name);
    }

    private static String name(String mod) {
        String title = Edition.titles.get(mod);
        return title != null && !title.trim().isEmpty() && title.length() <= 40 ? title : mod;
    }

    String json(boolean removed) {
        fields.put("outcome", "complete");
        fields.put("cleanup", removed ? "removed" : "retained");
        fields.put("disabled", Arrays.stream(Feature.values()).filter(Guard::blocked).map(f -> f.id).collect(java.util.stream.Collectors.toList()));
        fields.put("failed", Arrays.stream(Feature.values()).filter(Guard::failed).map(f -> f.id).collect(java.util.stream.Collectors.toList()));
        fields.put("phases", laps);
        fields.put("tests", tests);
        TreeMap<String, Object> pack = new TreeMap<String, Object>();
        pack.put("pack", "Sildur's Vibrant Shaders v2.03 Medium");
        pack.put("profile", "medium-still-v1");
        pack.put("status", shaderLaps.isEmpty() ? "pack-missing" : "complete");
        pack.put("phases", shaderLaps);
        fields.put("shaderTest", pack);
        return new GsonBuilder().setPrettyPrinting().create().toJson(fields);
    }
}
