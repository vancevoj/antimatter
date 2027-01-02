package rip.antimatter.bench;

import static rip.antimatter.core.Feature.DIRECT_SOLIDS;
import static rip.antimatter.core.Feature.GC_G1_ROOM;
import static rip.antimatter.core.Feature.LIMIT_WORKERS;
import static rip.antimatter.core.Feature.LONGER_REUSE;

import com.google.gson.GsonBuilder;
import rip.antimatter.client.DeviceSettings;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.machine.Machine;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;

/** What the site may be sent, in the form it knows since the first benchmark. A fixed list of fields: no log, no names of worlds or folders, nobody's account. */
final class Report {
    private final Map<String, Object> fields = new TreeMap<>();
    private final List<Map<String, Object>> laps = new ArrayList<>(), shaderLaps = new ArrayList<>(), tests = new ArrayList<>();

    /** Names of hardware and drivers come from outside: nothing that looks like a path or an address gets through. */
    static String label(String v) {
        if (v == null) return "unknown";
        v = v.replaceAll("(?i) +@ +(?=[0-9.]+ *[gm]hz)", " ");
        if (v.isBlank() || v.length() > 160 || v.contains("@") || v.contains("\\") || v.contains(":/") || v.startsWith("/") || v.matches(".*(?:^|\\s)/[^ ]+/.*")) return "unknown";
        String safe = v.replaceAll("[^a-zA-Z0-9 _.,+()/:#-]", "").strip();
        return safe.isEmpty() ? "unknown" : safe;
    }

    static String version(String mod) {
        return ModList.get().getModContainerById(mod).map(c -> label(c.getModInfo().getVersion().toString())).orElse("none");
    }

    /** neoforge, fabric or none. */
    /** G1, ZGC, Shenandoah, Parallel or Serial, by the names Java gives its collectors. */
    static String collector(List<String> names) {
        String all = String.join(" ", names);
        for (String s : List.of("G1", "ZGC", "Shenandoah")) if (all.contains(s)) return s;
        return all.contains("PS ") ? "Parallel" : all.contains("Copy") || all.contains("MarkSweep") ? "Serial" : "Other";
    }

    static String loader() {
        for (String[] l : new String[][]{{"net.fabricmc.loader.api.FabricLoader", "fabric"}, {"net.neoforged.neoforge.common.NeoForgeMod", "neoforge"}}) {
            try {
                Class.forName(l[0], false, Report.class.getClassLoader());
                return l[1];
            } catch (ClassNotFoundException | LinkageError other) {
                // the next one
            }
        }
        return "none";
    }

    private static Map<String, Boolean> choices(boolean recommended) {
        var out = new TreeMap<String, Boolean>();
        for (Feature f : List.of(LIMIT_WORKERS, DIRECT_SOLIDS, LONGER_REUSE, GC_G1_ROOM)) out.put(f.id, recommended ? Config.recommended(f) : f.on());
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
        fields.put("java", Runtime.version().feature());
        fields.put("os", label(Machine.OS));
        fields.put("cpu", label(cpu));
        fields.put("threads", Machine.THREADS);
        if (Machine.TOTAL_RAM > 0) fields.put("ramMiB", Machine.TOTAL_RAM >> 20);
        long free = freeRam();
        if (free > 0) fields.put("ramFreeMiB", free >> 20);
        fields.put("heapMiB", Machine.MAX_HEAP >> 20);
        fields.put("gpu", label(Machine.glRenderer));
        fields.put("graphics", Machine.gpuKind.name());
        fields.put("driver", label(BenchGame.driver()));
        if (Machine.vramKb > 0) fields.put("vramMiB", Machine.vramKb >> 10);
        fields.put("settings", choices(false));
        fields.put("recommended", choices(true));
        fields.put("heapHeadroomApplied", rip.antimatter.early.G1Room.status().contains("G1 requests"));
        var ids = ModList.get().getMods().stream().map(m -> m.getModId()).sorted().toList();
        fields.put("modCount", ids.size());
        fields.put("mods", ids);
        fields.put("multiplayer", false);
        fields.put("width", mc.getWindow().getWidth());
        fields.put("height", mc.getWindow().getHeight());
        fields.put("distance", mc.options.getEffectiveRenderDistance());
        fields.put("simulation", mc.options.simulationDistance().get());
        fields.put("quality", BenchGame.quality(mc));
        fields.put("preset", rip.antimatter.client.Goals.chosen(mc));
        fields.put("shaders", false);
        fields.put("frameGeneration", Feature.FRAMEGEN.on());
        fields.put("defaults", DeviceSettings.row());
        fields.put("changed", DeviceSettings.changed(mc));
        fields.put("distantLand", Feature.DISTANT_LAND.on());
        fields.put("resourcePacks", mc.getResourcePackRepository().getSelectedIds().size());
    }

    /** What the whole computer has left now: with next to nothing the system moves parts of the game to the disk, and frames wait for them. */
    private static long freeRam() {
        return java.lang.management.ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os ? os.getFreeMemorySize() : 0;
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
        if (mc.getWindow().getWidth() != (int) fields.get("width") || mc.getWindow().getHeight() != (int) fields.get("height")) fields.put("displayChanged", true);
    }

    /** What the whole program has used while a test ran. */
    static final class Load {
        private final long wall = System.nanoTime(), cpu = cpu(), count = gc(false), time = gc(true);

        private static long cpu() {
            try {
                if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) return os.getProcessCpuTime();
            } catch (RuntimeException | LinkageError unsupported) {
                // the report does without it
            }
            return -1;
        }

        /** What the thread that asks has worked so far, below 0 if that is not known. */
        static long thread() {
            try {
                var threads = ManagementFactory.getThreadMXBean();
                return threads.isCurrentThreadCpuTimeSupported() ? threads.getCurrentThreadCpuTime() : -1;
            } catch (RuntimeException | LinkageError unsupported) {
                return -1;
            }
        }

        static long gc(boolean time) {
            long sum = 0;
            for (var g : ManagementFactory.getGarbageCollectorMXBeans()) sum += Math.max(0, time ? g.getCollectionTime() : g.getCollectionCount());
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
        var row = s.values();
        load.into(row);
        row.putAll(why.values());
        row.put("settings", choices(false));
        if (phase != null) {
            var lap = new TreeMap<>(row);
            lap.put("name", phase);
            if (shaders) {
                lap.put("packInputs", Feature.PACK_INPUTS.on());
                lap.put("packMipmaps", Feature.PACK_MIPMAPS.on());
                lap.put("shaderFrames", withPack);
            }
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
        return Advice.of(tests, Machine.MAX_HEAP / 1073741824.0, Machine.TOTAL_RAM / 1073741824.0, mc.options.getEffectiveRenderDistance(), Report::name);
    }

    private static String name(String mod) {
        try {
            return ModList.get().getModContainerById(mod).map(c -> c.getModInfo().getDisplayName()).filter(n -> !n.isBlank() && n.length() <= 40).orElse(mod);
        } catch (RuntimeException | LinkageError e) {
            return mod;
        }
    }

    String json(boolean removed) {
        fields.put("outcome", "complete");
        fields.put("distance", Minecraft.getInstance().options.getEffectiveRenderDistance()); // 26.4.1 passes the setting on a moment after the world begins
        fields.put("cleanup", removed ? "removed" : "retained");
        fields.put("disabled", Arrays.stream(Feature.values()).filter(Guard::blocked).map(f -> f.id).toList());
        fields.put("failed", Arrays.stream(Feature.values()).filter(Guard::failed).map(f -> f.id).toList());
        var why = new TreeMap<String, Object>();
        for (Feature f : Feature.values()) if (!Guard.why(f).isEmpty()) why.put(f.id, Guard.why(f));
        if (!why.isEmpty()) fields.put("failedWhy", why);
        fields.put("collector", collector(ManagementFactory.getGarbageCollectorMXBeans().stream().map(java.lang.management.MemoryManagerMXBean::getName).toList()));
        fields.put("phases", laps);
        fields.put("tests", tests);
        var pack = new TreeMap<String, Object>();
        pack.put("pack", Pack.NAME);
        pack.put("profile", "medium-still-v1");
        pack.put("status", shaderLaps.isEmpty() ? "pack-missing" : "complete");
        pack.put("phases", shaderLaps);
        fields.put("shaderTest", pack);
        return new GsonBuilder().setPrettyPrinting().create().toJson(fields);
    }
}
