package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import net.minecraft.server.packs.resources.PreparableReloadListener;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Need-time for the background part of the first load: what the player is using now comes first.
 *
 * <p>The background part's applies run on the render thread with a frame budget, but a single apply step cannot be cut
 * (Sophisticated Backpacks rebuilds its shapes in one, 0.8 s on the 174-mod pack and 3.2 s on a 278-mod pack;
 * EntityRenderDispatcher builds every entity renderer in one). Each step is timed; one that took longer than a frame
 * budget is remembered ({@code .antimatter/needtime.txt}), and on the next launch it waits while the player uses the
 * menus. It runs when something needs the background part (a join, a screen), after a second without input, or 15 s
 * after the title. Order is untouched: the next listener's apply only arrives after this one, and a join waits for all.
 *
 * <p>Tried and removed (it did not earn its place, docs/NOTES-boot3.md 6): preparing what a world needs first and mod
 * listeners only in free threads, with the background workers niced below the render thread. On the pack the
 * background part ends with the serial model chain either way, and the nice slowed that chain under load.
 */
public final class NeedTime {
    /** Mod listeners whose apply (game thread) took longer than a frame budget last time, with the time in ms. */
    private static final Map<String, Long> HEAVY = new ConcurrentHashMap<>();
    /** This launch's longest single apply step per listener, in ms. */
    private static final Map<String, Long> APPLY_MS = new ConcurrentHashMap<>();
    static final long HEAVY_MS = 50;
    private static volatile boolean loaded;

    private NeedTime() {
    }

    public static boolean on() {
        return Feature.BOOT_NEED_TIME.on();
    }

    private static String key(PreparableReloadListener l) {
        String n = l.getClass().getName();
        int lambda = n.indexOf("$$Lambda");
        return lambda > 0 ? n.substring(0, lambda) : n;
    }

    /** A late apply step, tagged with its listener so the game thread can hold a heavy one (see Deferred.frame). */
    static final class Step implements Runnable {
        final String listener;
        final boolean heavy;
        private final Runnable r;

        Step(String listener, boolean heavy, Runnable r) {
            this.listener = listener;
            this.heavy = heavy;
            this.r = r;
        }

        @Override
        public void run() {
            long t0 = System.nanoTime();
            try {
                r.run();
            } finally {
                long ms = (System.nanoTime() - t0) / 1_000_000L;
                APPLY_MS.merge(listener, ms, Math::max);
            }
        }
    }

    /** The game thread executor for one late listener: its steps are tagged (heavy ones learned from the last launch). */
    static Executor applyFor(PreparableReloadListener l, Executor lateGame) {
        load();
        String k = key(l);
        // Vanilla's too: EntityRenderDispatcher builds every entity renderer in one apply step (0.9 s on the pack).
        boolean heavy = on() && HEAVY.containsKey(k);
        return r -> lateGame.execute(new Step(k, heavy, r));
    }

    // ---------------------------------------------------------------- learning

    /** Everything loaded: what was needed early this launch is remembered for the next. */
    static void finish() {
        try {
            Map<String, Long> heavy = new java.util.TreeMap<>();
            for (Map.Entry<String, Long> e : APPLY_MS.entrySet()) {
                if (e.getValue() >= HEAVY_MS) {
                    heavy.put(e.getKey(), e.getValue());
                }
            }
            if (APPLY_MS.isEmpty()) {
                heavy.putAll(HEAVY); // nothing measured this time: keep what was known
            }
            Path f = file();
            Files.createDirectories(f.getParent());
            List<String> lines = new ArrayList<>();
            lines.add("# Antimatter need-time: 'heavy <listener> <ms>': background apply steps longer than a frame budget,");
            lines.add("# held while the player uses the menus (learned on the last launch)");
            for (Map.Entry<String, Long> e : heavy.entrySet()) {
                lines.add("heavy " + e.getKey() + " " + e.getValue());
            }
            Files.write(f, lines);
        } catch (Throwable t) {
            Log.warn("Need-time: could not save what was needed: " + t);
        }
    }

    private static Path file() {
        return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("needtime.txt");
    }

    private static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            Path f = file();
            if (Files.isRegularFile(f)) {
                for (String s : Files.readAllLines(f)) {
                    if (s.isBlank() || s.startsWith("#")) {
                        continue;
                    }
                    if (s.startsWith("heavy ")) {
                        String[] p = s.trim().split(" ");
                        if (p.length == 3) {
                            HEAVY.put(p[1], Long.parseLong(p[2]));
                        }
                        continue;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- heavy applies

    private static volatile long lastInputNs = System.nanoTime();
    private static double lastMouseX = Double.NaN;
    private static double lastMouseY = Double.NaN;
    private static volatile int held;
    private static volatile String heldWhy = "";

    /** Mouse buttons and keys on the menus (screen events). */
    static void input() {
        lastInputNs = System.nanoTime();
    }

    /** Lab: a player busy on the menus until this many seconds after the title (-Dantimatter.boot.labInputUntil). */
    private static final double LAB_INPUT_UNTIL = Double.parseDouble(System.getProperty("antimatter.boot.labInputUntil", "-1"));

    /** The player touched mouse or keyboard in the last second. */
    static boolean active() {
        if (LAB_INPUT_UNTIL > 0) {
            double title = BootClock.boot("title");
            if (title >= 0 && BootClock.now() - title < LAB_INPUT_UNTIL) {
                lastInputNs = System.nanoTime();
            }
        }
        return System.nanoTime() - lastInputNs <= 1_000_000_000L;
    }

    /**
     * May a heavy background apply run now? It runs when something waits for the background part (a join, a screen that
     * needs it), when the player has not touched mouse or keyboard for a second (the menus are only being looked at), or
     * 15 s after the title at the latest. Otherwise the menus keep their frames and the step waits.
     */
    static boolean heavyMayRun(boolean waited) {
        if (waited) {
            heldWhy = "a join or screen waited";
            return true;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        double x = mc.mouseHandler.xpos();
        double y = mc.mouseHandler.ypos();
        if (x != lastMouseX || y != lastMouseY) {
            lastMouseX = x;
            lastMouseY = y;
            lastInputNs = System.nanoTime();
        }
        double title = BootClock.boot("title");
        if (title >= 0 && BootClock.now() - title > 15) {
            heldWhy = "15 s after the title";
            return true;
        }
        if (!active()) {
            heldWhy = "menus idle for 1 s";
            return true;
        }
        held++;
        return false;
    }

    private static final Map<String, Long> EARLY = new ConcurrentHashMap<>();

    /**
     * First-use guard fired: something asked for what the background part builds before it was there (a draw skipped,
     * a screen or a login waited). Counted for /antimatter boot, so the need classes can be checked against real use.
     */
    public static void early(String what) {
        EARLY.merge(what, 1L, Long::sum);
    }

    public static List<String> report() {
        if (!on()) {
            return List.of("Need-time order: off");
        }
        return Collections.singletonList(String.format("Need-time: %d heavy background applies known (%s), held %d frames, last ran because: %s",
                HEAVY.size(), String.join(", ", HEAVY.keySet().stream().map(k -> k.substring(k.lastIndexOf('.') + 1) + " " + HEAVY.get(k) + " ms").toList()),
                held, heldWhy.isEmpty() ? "-" : heldWhy)
                + (EARLY.isEmpty() ? "; nothing asked for it early" : "; asked for early: " + new java.util.TreeMap<>(EARLY)));
    }
}
