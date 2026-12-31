package ee.vance.antimatter.probe;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.machine.Machine;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Self-healing after the GPU hung on something Antimatter submitted (Intel i915 "GPU HANG ... context reset" on a
 * Meteor Lake iGPU: the game froze 10 to 20 s, ran a few seconds, froze again).
 *
 * <p>Seen as: the render thread held inside a GL or GLFW call for 2 s or more in a world while the window has focus (the
 * driver waiting for the GPU; {@link StallWatch} watches), or {@code glGetGraphicsResetStatus} reporting a reset after a
 * frame that long. What counts is decided in {@link StallVerdict} (the render thread mostly asleep in the driver, window
 * focused; right after a join or reload only from 5 s and only on a hardware GPU). Each time, the newest GPU path still
 * on steps aside for the session, one step per event, in this order: the GL 4.3 indirect draw path (page draws, the
 * box test and terrain.indirect together: any one of them keeps indirect draws on, and a hang on Intel graphics came
 * from that path, so turning off one of them alone did not stop it), buffer compaction, then the whole region store.
 * {@link StallVerdict.Memory} decides what later launches on this GL renderer and driver version keep off
 * ({@code config/antimatter-gpu.properties}): never on a software renderer, only after two sessions or a confirmed
 * reset, and only for 3 launches before one retry. {@code probe.stallStepAside = false} turns all of this off.
 */
public final class GpuReset {
    /** Newest and riskiest first, one step per event; a step's features share one GPU path and go off together. */
    private static final Feature[][] LADDER = {
            {Feature.TERRAIN_OCCLUSION},
            {Feature.GPU_STOPS},
            {Feature.QUEUE_LANE},
            {Feature.TERRAIN}};
    private static final String FILE = "antimatter-gpu.properties";
    private static boolean loaded;
    private static String key;
    private static long events;

    private GpuReset() {
    }

    private static Path file() {
        return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    static boolean software() {
        return Machine.gpuKind == ee.vance.antimatter.early.HardwareDefaults.GpuKind.SOFTWARE || StallVerdict.software(Machine.glRenderer);
    }

    private static Properties read() throws java.io.IOException {
        Properties p = new Properties();
        Path f = file();
        if (Files.isRegularFile(f)) {
            try (Reader r = Files.newBufferedReader(f)) {
                p.load(r);
            }
        }
        return p;
    }

    private static void write(Properties p) throws java.io.IOException {
        Path f = file();
        if (p.isEmpty() && !Files.exists(f)) {
            return;
        }
        Files.createDirectories(f.getParent());
        try (Writer w = Files.newBufferedWriter(f)) {
            p.store(w, "Antimatter: GPU paths that stalled this GPU and driver (key: name / driver). A path is remembered"
                    + " after two sessions with a stall on it (or a confirmed GPU reset), stays off for 3 launches, then is tried again."
                    + " Remove a line or this file to try at once.");
        }
    }

    /** Render thread, the first frame (GL is up): paths remembered for this GPU and driver stay off, or get their retry. */
    public static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        key = Machine.glRenderer + " / " + Machine.driver;
        if (!Config.stallStepAside) {
            return;
        }
        try {
            if (!Files.isRegularFile(file())) {
                return;
            }
            Properties p = read();
            List<String> log = new ArrayList<>();
            List<String> off = new StallVerdict.Memory(p, key).launch(software(), log);
            for (String line : log) {
                Log.info("GPU stall memory (config/" + FILE + "): " + line);
            }
            for (String id : off) {
                Feature ft = byId(id);
                if (ft != null) {
                    Guard.disable(ft, "this GPU and driver stalled with it on before (config/" + FILE + ")");
                }
            }
            write(p);
        } catch (Throwable t) {
            Log.warn("GPU stall memory not readable: " + t);
        }
    }

    /**
     * Render thread: the GPU held the driver or reset ({@code how}; {@code confirmedReset}: the driver said so, or held a hardware GPU 10 s or more),
     * {@code stack} is where the render thread waited. The next path on the ladder steps aside for this session; whether
     * it stays off for later launches is {@link StallVerdict.Memory}'s call.
     */
    public static void detected(String how, String stack, boolean confirmedReset) {
        events++;
        if (!Config.stallStepAside) {
            Log.warn("GPU stall: " + how + " (probe.stallStepAside is off: nothing steps aside). Render thread was at:\n" + stack);
            return;
        }
        List<Feature> step = new ArrayList<>();
        for (Feature[] s : LADDER) {
            for (Feature f : s) {
                if (f.on()) {
                    step.add(f);
                }
            }
            if (!step.isEmpty()) {
                break;
            }
        }
        if (step.isEmpty()) {
            Log.warn("GPU stall: " + how + "; every GPU path on the list is already off. Render thread was at:\n" + stack);
            return;
        }
        List<String> ids = new ArrayList<>();
        for (Feature f : step) {
            Guard.disable(f, "GPU stall (" + how + ")");
            ids.add(f.id);
        }
        String kept;
        try {
            String when = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT));
            Properties p = read();
            StallVerdict.Memory m = new StallVerdict.Memory(p, key);
            java.util.LinkedHashSet<String> results = new java.util.LinkedHashSet<>();
            for (String id : ids) {
                results.add(m.stall(id, how + ", " + when, confirmedReset, software()));
            }
            write(p);
            kept = String.join("; ", results);
        } catch (Throwable t) {
            kept = "this session only (memory not writable: " + t + ")";
        }
        Log.warn("GPU stall: " + how + "; " + String.join(" and ", ids) + (ids.size() == 1 ? " steps" : " step") + " aside, " + kept
                + ". Render thread was at:\n" + stack);
    }

    /**
     * Vulkan, right before the game ends itself: the graphics card did not answer for six seconds or its device is lost.
     * No frame comes after this, so the newest path is written down here; the next launches start without it.
     */
    public static void fatal() {
        if (fatal) {
            return;
        }
        fatal = true;
        if (ee.vance.antimatter.modern.PlainTargets.remember()) return;
        load();
        detected("the graphics card stopped answering and Minecraft ends", format(Thread.currentThread().getStackTrace()), true);
    }

    private static boolean fatal;

    private static String format(StackTraceElement[] st) {
        StringBuilder b = new StringBuilder();
        for (int i = 2; i < st.length; i++) {
            b.append("\tat ").append(st[i]).append('\n');
        }
        return b.toString();
    }

    private static Feature byId(String id) {
        for (Feature f : Feature.values()) {
            if (f.id.equals(id)) {
                return f;
            }
        }
        return null;
    }

    static long events() {
        return events;
    }
}
