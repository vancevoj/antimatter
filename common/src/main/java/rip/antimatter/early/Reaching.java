package rip.antimatter.early;

import rip.antimatter.frame.GpuTimer;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;
import java.util.*;

/** The shared quality controller runs only for Best Graphics. Changes requiring a rebuild wait for a menu. */
public final class Reaching {
    private static Reach reach;
    private static Ladder ladder;
    private static int[] used;
    private static long[] cpu, gpu;
    private static int count, samples;
    private static long start, busy, lastGpu, updates;
    private static boolean menu, reading;
    private static int hz;
    /** For Distant Land: what one frame works, and how much of it the land may have. */
    private static long work, landMay = -1;
    private static boolean landLess;
    private static final double LAND_MOST = .55;

    private Reaching() {}

    public static boolean on() { return Goals.graphics() && !rip.antimatter.bench.Bench.running(); }
    public static long updates() { return updates; }

    /** How long a frame has worked, instead of how far apart two frames are, which says nothing with VSync. */
    public static long frame(long interval) { return on() && work > 0 && interval > 0 ? work : interval; }

    /** What Distant Land may cost in a frame, in nanoseconds; 0: as always, -1: it stays as it is. */
    public static long land() { return on() ? landMay : 0; }

    /** Whether Distant Land has to become less when it costs more than that. While frames are in time it never does. */
    public static boolean landLess() { return !on() || landLess; }

    /** Whether the player has locked this choice for Distant Land, so that it is not taken back. */
    public static boolean keeps(String key) { return on() && Goals.locked(key); }

    public static void forget() {
        landMay = -1;
        landLess = false;
        work = 0;
        reach = null;
        used = null;
        ladder = null;
        reading = false;
    }

    /** The player has locked something or given it back: what was measured goes on counting. */
    static void relocked() {
        if (reach == null) return;
        ladder = Goals.ladder();
        reach = reach.with(ladder, Goals.steps(Goals.owned()));
        if (reach == null) used = null;
        else used = reach.at().clone();
        hz = Goals.hz();
    }

    private static void reset(long now) {
        count = samples = 0;
        busy = 0;
        start = now;
        lastGpu = GpuTimer.collected();
    }

    public static void tick(Minecraft mc) {
        if (!on()) return;
        boolean open = mc.currentScreen != null;
        long now = System.nanoTime();
        if (reach == null) {
            if (cpu == null) { cpu = new long[2048]; gpu = new long[2048]; }
            ladder = Goals.ladder();
            used = Goals.first(ladder);
            Map<String, String> values = Goals.steps(Goals.owned());
            for (int i = 0; i < used.length; i++) {
                Ladder.Knob k = ladder.knobs.get(i);
                int at = k.of(values.getOrDefault(k.key(), ""));
                if (at >= 0) used[i] = at;
            }
            reach = new Reach(ladder, used.clone());
            hz = Goals.hz();
            menu = open;
            reset(now);
        }
        if (open && !menu) {
            Goals.check();
            if (!on()) return;
            hz = Goals.hz();
            reach.menu(1000.0 / hz, GameOptions.flag("terrain.distantLand", false) ? .06 : 0);
            apply(true);
            GameOptions.flush();
        }
        menu = open;
        reading = !open && mc.theWorld != null && mc.thePlayer != null && !mc.isGamePaused() && Display.isActive();
        if (!reading) reset(now);
    }

    public static void worked(long now, long cpuNs, long toSwap) {
        if (!reading || reach == null || !on()) return;
        if (count < cpu.length) {
            cpu[count++] = toSwap;
            busy += cpuNs;
        }
        long sample = GpuTimer.collected();
        if (lastGpu != sample && samples < gpu.length) {
            lastGpu = sample;
            work = GpuTimer.lastGpuTime();
            if (!rip.antimatter.land.Land.measuring()) gpu[samples++] = work;
        }
        if (now - start < 1_000_000_000L) return;
        Goals.check();
        if (!on()) return;
        if (count >= 4) {
            double c = Reach.processor(busy / 1e6 / count, most(cpu, count));
            double g = samples == 0 ? 0 : most(gpu, samples);
            // The land and everything else each have their part of the frame. So the land never makes the whole picture smaller, and takes itself back instead.
            double frame = 1000.0 / hz, land = Math.min(rip.antimatter.land.Land.cost() / 1e6, .9 * g), others = g - land, room = Math.min(land, LAND_MOST * frame);
            if (reach.second(c, others * frame / (frame - room), frame, 0, false))
                apply(false);
            double left = Math.max(rip.antimatter.land.LandPace.allowance((long) (frame * 1e6)) / 1e6, Math.min(LAND_MOST * frame, Reach.FULL * frame - others / ladder.size(reach.at())));
            landLess = Math.max(c, g) > Reach.HIGH * frame || reach.stuck();
            landMay = (long) (1e6 * (landLess && land <= left ? Math.max(land, left) : left));
            updates++;
        }
        reset(now);
    }

    private static void apply(boolean allowRebuild) {
        int[] next = reach.at();
        boolean changed = false;
        for (int i = 0; i < next.length; i++) {
            Ladder.Knob k = ladder.knobs.get(i);
            if (used[i] == next[i] || !allowRebuild && (!k.live() || k.key().equals("renderDistance"))) continue;
            GameOptions.set(k.key(), k.values()[next[i]]);
            used[i] = next[i];
            changed = true;
        }
        if (changed) Goals.adjusted();
    }

    private static double most(long[] v, int n) {
        if (n == 0) return 0;
        long[] s = Arrays.copyOf(v, n);
        Arrays.sort(s);
        return s[Math.min(n - 1, n * 9 / 10)] / 1e6;
    }

}
