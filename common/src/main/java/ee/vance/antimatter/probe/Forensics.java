package ee.vance.antimatter.probe;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.frame.FrameTimeline;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Names the mod behind long frames. A daemon thread watches the frame clock and samples the render thread's stack
 * only while a frame is already over budget, so normal frames pay nothing but two volatile writes.
 *
 * <p>Blame goes to the first non-vanilla, non-loader frame from the top of the stack: a class in a mod's package, or
 * a mixin handler whose name carries the mod id ({@code handler$xxx$modid$method}).
 */
public final class Forensics {
    private static volatile long frameStart;
    private static volatile long frameId;
    private static volatile Thread renderThread;
    private static volatile Thread watcher;

    private static final Map<String, String> PACKAGE_TO_MOD = new ConcurrentHashMap<>();
    private static final Set<String> MOD_IDS = ConcurrentHashMap.newKeySet();
    private static final Map<String, double[]> BLAME = new ConcurrentHashMap<>(); // mod -> {samples, frames, worstMs}
    private static final Map<String, String> EXAMPLE = new ConcurrentHashMap<>();
    private static volatile long longFrames;

    private Forensics() {
    }

    public static void registerMod(String modId, Set<String> packages) {
        MOD_IDS.add(modId);
        for (String p : packages) {
            PACKAGE_TO_MOD.putIfAbsent(p, modId);
        }
    }

    public static void frameBegin(long now) {
        if (!Watch.on()) {
            frameStart = 0;
            return;
        }
        if (watcher == null) {
            renderThread = Thread.currentThread();
            start();
        }
        frameStart = now;
        frameId++;
    }

    public static void frameEnd(long now) {
        frameStart = 0;
    }

    private static synchronized void start() {
        if (watcher != null || !Feature.FORENSICS.on()) {
            return;
        }
        watcher = new Thread(Forensics::watch, "Antimatter stall forensics");
        watcher.setDaemon(true);
        watcher.setPriority(Thread.NORM_PRIORITY - 1);
        watcher.start();
    }

    private static void watch() {
        try {
            if (PACKAGE_TO_MOD.isEmpty()) {
                ee.vance.antimatter.platform.Seam.modPackages(Forensics::registerMod); // who is who, only once somebody looks
            }
            watchLoop();
        } finally {
            synchronized (Forensics.class) {
                watcher = null;
            }
        }
    }

    private static void watchLoop() {
        long blamedFrame = -1;
        Map<String, Integer> perFrame = new HashMap<>();
        // Samples only while someone looks (Watch); the thread ends with the look and starts again with the next one.
        while (Feature.FORENSICS.on() && Watch.on()) {
            try {
                Thread.sleep(4);
            } catch (InterruptedException e) {
                return;
            }
            long start = frameStart;
            long id = frameId;
            if (start == 0) {
                continue;
            }
            double avg = FrameTimeline.interval();
            long threshold = Config.stallThresholdMs > 0 ? Config.stallThresholdMs * 1_000_000L
                    : (long) Math.max(20_000_000.0, 2.0 * avg);
            long age = System.nanoTime() - start;
            if (age < threshold) {
                continue;
            }
            Thread rt = renderThread;
            if (rt == null) {
                continue;
            }
            StackTraceElement[] stack = rt.getStackTrace();
            if (frameStart != start) {
                continue; // frame ended while we sampled
            }
            String culprit = blame(stack);
            if (id != blamedFrame) {
                blamedFrame = id;
                longFrames++;
                perFrame.clear();
                double[] b = BLAME.computeIfAbsent(culprit, k -> new double[3]);
                b[1]++;
            }
            double[] b = BLAME.computeIfAbsent(culprit, k -> new double[3]);
            b[0]++;
            b[2] = Math.max(b[2], age / 1e6);
            EXAMPLE.putIfAbsent(culprit, topFrame(stack, culprit));
        }
    }

    static String blame(StackTraceElement[] stack) {
        for (StackTraceElement e : stack) {
            String mod = modOf(e);
            if (mod != null) {
                return mod;
            }
        }
        return "minecraft";
    }

    private static String modOf(StackTraceElement e) {
        String m = e.getMethodName();
        // Mixin handler merged into a vanilla class: handler$zza000$modid$name, redirect$..., wrapOperation$...
        int d1 = m.indexOf('$');
        if (d1 > 0) {
            String[] parts = m.split("\\$");
            for (String p : parts) {
                if (MOD_IDS.contains(p) && !isPlatform(p)) {
                    return p;
                }
            }
        }
        String cls = e.getClassName();
        int dot = cls.lastIndexOf('.');
        if (dot < 0) {
            return null;
        }
        String mod = PACKAGE_TO_MOD.get(cls.substring(0, dot));
        if (mod == null || isPlatform(mod)) {
            return null;
        }
        return mod;
    }

    /**
     * The mod whose work the thread is doing, by id, or null for Minecraft's own. A mod that only wraps a method of the game and has passed
     * the call on is not it: everything inside would count for it, the drawing of the whole world for example.
     */
    public static String worker(StackTraceElement[] stack) {
        boolean passedOn = false;
        for (StackTraceElement e : stack) {
            String m = e.getMethodName();
            if (m.startsWith("mixinextras$bridge$") || m.contains("$mixinextras$wrapped$")) {
                passedOn = true;
                continue;
            }
            int dot = e.getClassName().lastIndexOf('.');
            String mod = modOf(e);
            if (mod == null && dot > 0 && "antimatter".equals(PACKAGE_TO_MOD.get(e.getClassName().substring(0, dot)))) mod = "antimatter";
            if (mod == null || mod.equals("java") || mod.equals("fabricloader") || mod.equals("fabric-api") || mod.startsWith("fabric-")) continue;
            if (!passedOn) return mod;
            passedOn = false;
        }
        return null;
    }

    /** Learns which package belongs to which mod, if nobody has asked yet. */
    public static void know() {
        if (MOD_IDS.isEmpty()) ee.vance.antimatter.platform.Seam.modPackages(Forensics::registerMod);
    }

    /** The first mod in the stack other than Minecraft and NeoForge (Antimatter included), else null. */
    static String owner(StackTraceElement[] stack) {
        for (StackTraceElement e : stack) {
            String cls = e.getClassName();
            int dot = cls.lastIndexOf('.');
            String mod = dot < 0 ? null : PACKAGE_TO_MOD.get(cls.substring(0, dot));
            if (mod == null) {
                mod = modOf(e);
            }
            if (mod != null && !mod.equals("minecraft") && !mod.equals("neoforge")) {
                return mod;
            }
        }
        return null;
    }

    private static boolean isPlatform(String mod) {
        return mod.equals("minecraft") || mod.equals("neoforge") || mod.equals("antimatter");
    }

    private static String topFrame(StackTraceElement[] stack, String culprit) {
        for (StackTraceElement e : stack) {
            if (culprit.equals(modOf(e))) {
                return e.getClassName() + "." + e.getMethodName();
            }
        }
        return stack.length > 0 ? stack[0].getClassName() + "." + stack[0].getMethodName() : "?";
    }

    public static List<String> report(int max) {
        List<Map.Entry<String, double[]>> rows = new ArrayList<>(BLAME.entrySet());
        rows.sort((a, b) -> Double.compare(b.getValue()[0], a.getValue()[0]));
        List<String> out = new ArrayList<>();
        out.add(StallWatch.line());
        out.add("Long frames: " + longFrames + " (stalls are watched while you look: for 5 minutes after any /antimatter command, or while F3 is open)");
        for (int i = 0; i < Math.min(max, rows.size()); i++) {
            var r = rows.get(i);
            out.add(String.format("%s: %d frames, %d samples, worst %.0f ms (%s)", r.getKey(), (long) r.getValue()[1],
                    (long) r.getValue()[0], r.getValue()[2], EXAMPLE.getOrDefault(r.getKey(), "?")));
        }
        return out;
    }

    public static void clear() {
        BLAME.clear();
        EXAMPLE.clear();
        longFrames = 0;
        Log.info("Stall forensics cleared");
    }
}
