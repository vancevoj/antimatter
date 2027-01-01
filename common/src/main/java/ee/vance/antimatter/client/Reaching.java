package ee.vance.antimatter.client;

import ee.vance.antimatter.api.PackLevels;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.Goal;
import ee.vance.antimatter.early.Ladder;
import ee.vance.antimatter.early.Reach;
import ee.vance.antimatter.frame.FrameTimeline;
import ee.vance.antimatter.frame.GpuTimer;
import ee.vance.antimatter.land.Land;
import ee.vance.antimatter.land.LandPace;
import ee.vance.antimatter.machine.Machine;
import net.minecraft.client.Minecraft;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Best Graphics at work: once a second {@link Reach} hears how long the processor and the graphics card really worked, and what it answers is set.
 * Where it comes to rest is remembered for this graphics card, window size, refresh rate, and with or without a shader pack and Distant Land.
 */
public final class Reaching {
    public static final String LEARNED_KEY = "video.goalKnown";
    private static final int KEPT = 8;
    /** For tests. */
    private static final boolean TRACE = Boolean.getBoolean("goal.trace");
    private static int traced;
    /** A world that has just been joined or is built again is full of work that does not come back: this long it is not judged. */
    private static final long ARRIVING = 5_000_000_000L;
    /** So long after a pack was made anew. */
    private static final long MADE = 3_000_000_000L;

    /** These load the game's textures or models again. */
    private static final java.util.Set<String> LOADS = java.util.Set.of("textureFiltering", "graphicsMode", "mipmapLevels");

    /** What may change: only what goes from one frame to the next, also a pack's programs because every frame is late, also what builds the world anew, or everything. */
    private enum When {
        PLAYING, URGENT, JOINING, MENU;

        boolean may(Ladder.Knob k) {
            return k.live() || this == MENU || this == URGENT && k.slow() || this == JOINING && !LOADS.contains(k.key());
        }
    }

    /** The pack that draws, if it is one of ours with levels of quality, or null. */
    static String ours() {
        var packs = PackLevels.source();
        return packs == null ? null : packs.drawing();
    }

    /** A pack draws the world. Ours count from the moment a world is joined, also while they are still being made. */
    static boolean pack() {
        return ShaderBridge.packActive() || ours() != null;
    }
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private static Ladder ladder;
    private static Reach reach;
    private static String key;
    private static boolean saved, wasPaused;
    /** The work of single frames in this second, in nanoseconds. */
    private static final long[] cpu = new long[1024], gpu = new long[1024];
    private static int cpus, gpus, frames;
    private static long gpuSeen = -1, second, busyRender, busyDraw, drawThread;
    private static volatile boolean on;
    /** For Distant Land: what one frame works, how much of it the land may have, and when something else changed last. */
    private static volatile long work, landMay, changedAt;
    private static volatile boolean landLess;
    private static Object level;
    private static long calmFrom, joined;
    /** Some packs are there only a moment after the world: what was learned with them still counts from the start then. */
    private static final long JOINED = 5_000_000_000L;

    private Reaching() {
    }

    /** How long a frame has worked, instead of how far apart two frames are, which says nothing with VSync. */
    public static long frame(long interval) {
        return on && work > 0 && interval > 0 ? work : interval;
    }

    /** What Distant Land may cost in a frame, in nanoseconds; 0: as always, -1: it stays as it is. */
    public static long land() {
        return on ? landMay : 0;
    }

    /** Whether Distant Land has to become less when it costs more than that. While frames are in time it never does. */
    public static boolean landLess() {
        return !on || landLess;
    }

    /** A frame was handed to the screen. Render thread. */
    private static void submitted(long worked) {
        if (!on) return;
        frames++;
        if (cpus < cpu.length) cpu[cpus++] = worked;
        long f = GpuTimer.lastSampleFrame();
        if (f == gpuSeen) return;
        gpuSeen = f;
        long g = (long) GpuTimer.lastGpuTime();
        if (g > 0 && gpus < gpu.length) gpu[gpus++] = g;
        work = g;   // what the processor does for the land is counted by itself (Land.spent)
    }

    /** Once a tick. */
    static void tick(Minecraft mc) {
        boolean now = Goals.graphics() && mc.level != null && !Config.safeMode();
        if (now != on) {
            on = now;
            PackLevels.byItself(now);
            FrameTimeline.worker = now ? Reaching::submitted : null;
            work = 0;
            landMay = -1; // until the first second of play has been judged
            landLess = false;
            start(joined = System.nanoTime());
            // A world is joined, nothing of it is built yet: whoever never opens a menu gets what was learned for this computer and this pack too.
            if (now && !(reach != null && key(mc).equals(key))) begin(mc, key(mc), When.JOINING);
            if (!now) {
                if (Goals.graphics()) {   // both files say the same after the next start
                    Goals.save();
                    mc.options.save();
                }
                reach = null;
                key = null;
                level = null;
            }
        }
        if (!now) return;
        long time = System.nanoTime();
        boolean paused = mc.isPaused() || VideoValues.menu(mc) || wasPaused && VideoValues.busy(mc); // on a server the game goes on behind the menu
        if (paused && !wasPaused && reach != null) menu(mc);
        wasPaused = paused;
        if (paused || VideoValues.busy(mc)) {   // menus, loading and a window in the background say nothing about the world
            start(time);
            return;
        }
        var packs = PackLevels.source();
        if (packs != null && packs.changing()) {   // the old picture is still there, and the work of making the new one beside it
            calmFrom = Math.max(calmFrom, time + MADE);
            start(time);
            return;
        }
        // Once a second, and after less than half of one when frames are far too late.
        if (time - second < 1_000_000_000L && !(time - second > 400_000_000L && time > calmFrom && key(mc).equals(key) && frames >= 10 && most(gpu, gpus) > Reach.FAR * 1000 / VideoValues.hz(mc))) return;
        if (mc.level != level) {
            level = mc.level;
            calmFrom = time + ARRIVING;
        }
        String k = key(mc);
        if (!k.equals(key)) begin(mc, k, time - joined < JOINED ? When.JOINING : When.PLAYING);
        else if (time > calmFrom && frames >= 10 && gpus > 0) judge(mc);
        start(time);
    }

    private static void start(long time) {
        second = time;
        cpus = gpus = frames = 0;
        busyRender = busy(Thread.currentThread().threadId());
        busyDraw = busy(drawing());
    }

    private static long busy(long thread) {
        try {
            return thread <= 0 ? 0 : Math.max(0, THREADS.getThreadCpuTime(thread));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static long drawing() {
        if (drawThread == 0) {
            drawThread = -1;
            Thread[] all = new Thread[Thread.activeCount() + 32];
            int n = Thread.enumerate(all);
            for (int i = 0; i < n; i++) if (all[i].getName().equals("Antimatter Draw")) drawThread = all[i].threadId();
        }
        return drawThread;
    }

    /** What nine of ten stay under, in milliseconds. */
    private static double most(long[] v, int n) {
        if (n == 0) return 0;
        long[] s = Arrays.copyOf(v, n);
        Arrays.sort(s);
        return s[Math.min(n - 1, n * 9 / 10)] / 1e6;
    }

    private static void judge(Minecraft mc) {
        double frame = 1000. / VideoValues.hz(mc), g = most(gpu, gpus), c;
        // How long the threads of a frame were really busy. The time from its beginning to the swap is no more than a limit: with VSync the driver may wait for the screen in the middle of it.
        double busy = Math.max(busy(Thread.currentThread().threadId()) - busyRender, busy(drawing()) - busyDraw) / 1e6 / frames, wall = most(cpu, cpus);
        c = Reach.processor(busy, VideoValues.MODERN ? 0 : wall);
        boolean land = Feature.DISTANT_LAND.on();
        long rest = System.nanoTime() - changedAt;
        if (reach.second(c, g, frame, land ? .06 : 0, land && Land.changing())) set(mc, reach.urgent() ? When.URGENT : When.PLAYING);
        // The land gets most of what is left, but only while everything else is at rest, and gives way only when nothing else can.
        double left = (Reach.FULL * frame - Math.max(c, g)) * 1e6;
        landLess = reach.stuck();
        landMay = !landLess && (left < 0 || rest < 10_000_000_000L) ? -1 : Math.max(LandPace.allowance((long) (frame * 1e6)), (long) (Land.cost() + (landLess ? 1 : .7) * left));
        if (reach.settled() && !saved) learn(mc);
        if (TRACE && ++traced % 5 == 0) Log.info(String.format(Locale.ROOT, "Goal trace: processor %.2f (busy %.2f, to the swap %.2f), graphics card %.2f of %.2f ms, land may cost %.3f%s ms; %s", c, busy, wall, g, frame, landMay / 1e6, landLess ? " or less" : "", Land.stats()));
    }

    private static String key(Minecraft mc) {
        var w = mc.getWindow();
        return (Machine.glRenderer + " " + w.getWidth() + "x" + w.getHeight() + " " + VideoValues.hz(mc) + (pack() ? ours() == null ? " pack" : " " + ours() : "")
                + (Feature.DISTANT_LAND.on() ? " land" : "")).replaceAll("[|>;=]", " ");
    }

    /** Another monitor, window or pack: begin with what was learned for it, else with an estimate. */
    private static void begin(Minecraft mc, String k, When when) {
        key = k;
        ladder = Goals.ladder(mc);
        var w = mc.getWindow();
        int[] at = ladder.first(Ladder.guess(DeviceSettings.tier(), (long) w.getWidth() * w.getHeight(), pack(), ours() != null), Reach.FULL * 1000 / VideoValues.hz(mc));
        Map<String, String> known = Goal.values(learned().getOrDefault(k, ""));
        var values = VideoValues.all(mc);
        for (int i = 0; i < at.length; i++) {
            Ladder.Knob knob = ladder.knobs.get(i);
            int was = knob.of(known.getOrDefault(knob.key(), ""));
            if (was >= 0) at[i] = was;
            if (when != When.PLAYING && when.may(knob)) continue;
            int now = knob.of(values.get(knob.key()).get().get());
            if (now < 0 && knob.live()) now = 0; // Auto is one of the smaller sizes
            if (now >= 0 && !knob.live()) at[i] = now; // it changes in the next menu
        }
        reach = new Reach(ladder, at);
        calmFrom = System.nanoTime() + ARRIVING;
        saved = !known.isEmpty();
        set(mc, when);
    }

    /** Best Graphics was just chosen: a menu is open, so the world may be built again this once. */
    static void chosen(Minecraft mc) {
        begin(mc, key(mc), When.MENU);
    }

    /** Other settings count now: nothing goes on from here. */
    static void forget() {
        key = null;
    }

    private static void menu(Minecraft mc) {
        // Programs of a pack cannot go down again before the next menu: more room is left for a harder place.
        if (reach.menu(1000. / VideoValues.hz(mc), (Feature.DISTANT_LAND.on() ? .06 : 0) + (pack() ? .12 : 0))) {
            Map<String, String> before = Goals.now(mc);
            set(mc, When.MENU);
            VideoValues.settle(mc, before);
        }
        if (reach.settled()) learn(mc);
    }

    private static void set(Minecraft mc, When when) {
        var values = VideoValues.all(mc);
        String far = values.get("renderDistance").get().get();
        Map<String, String> ours = new LinkedHashMap<>();
        StringBuilder said = new StringBuilder();
        for (var e : ladder.values(reach.at()).entrySet()) {
            var v = values.get(e.getKey());
            Ladder.Knob k = ladder.knobs.stream().filter(x -> x.key().equals(e.getKey())).findFirst().orElse(null);
            if (v == null || k == null && (when == When.PLAYING || when == When.URGENT || when == When.JOINING && LOADS.contains(e.getKey())) || k != null && !when.may(k)) continue;
            String is = v.get().get();
            if (!is.equals(e.getValue())) {
                v.set().accept(e.getValue());
                said.append(said.isEmpty() ? "" : ", ").append(e.getKey()).append(' ').append(is).append(" to ").append(v.get().get());
            }
            ours.put(e.getKey(), v.get().get()); // the game may allow less
        }
        Goals.adjusted(ours);
        if (said.isEmpty()) return;
        // The server sends as far as it was told. Told only with the next saving, all the new land would come in one frame in the middle of playing.
        if (!far.equals(values.get("renderDistance").get().get())) mc.options.broadcastOptions();
        changedAt = System.nanoTime();
        saved = false;
        long load = Math.round(100 * reach.load(1000. / VideoValues.hz(mc)));
        Log.info("Best Graphics, " + (load > 0 ? load + " percent of a frame at " : "an estimate for ") + VideoValues.hz(mc) + " Hz" + (load > 0 ? " in use: " : ": ") + said);
    }

    // ---- what was learned

    private static Map<String, String> learned() {
        Map<String, String> out = new LinkedHashMap<>();
        for (String s : Config.videoGoalLearned.split("\\|")) {
            int at = s.indexOf('>');
            if (at > 0) out.put(s.substring(0, at), s.substring(at + 1));
        }
        return out;
    }

    private static void learn(Minecraft mc) {
        saved = true;
        Map<String, String> all = learned(), v = new LinkedHashMap<>();
        for (int i = 0; i < ladder.knobs.size(); i++) v.put(ladder.knobs.get(i).key(), ladder.knobs.get(i).values()[reach.at()[i]]);
        String text = Goal.text(v);
        if (text.equals(all.remove(key))) return;
        all.put(key, text);
        while (all.size() > KEPT) all.remove(all.keySet().iterator().next());
        StringBuilder s = new StringBuilder();
        all.forEach((k, t) -> s.append(s.isEmpty() ? "" : "|").append(k).append('>').append(t));
        Config.videoGoalLearned = s.toString();
        Config.set(LEARNED_KEY, Config.videoGoalLearned);
        Goals.save();
        mc.options.save();
        Log.info("Best Graphics has come to rest: " + key + ", " + text);
    }
}
