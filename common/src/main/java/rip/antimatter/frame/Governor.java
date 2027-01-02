package rip.antimatter.frame;

import rip.antimatter.core.Feature;
import rip.antimatter.early.Goals;
import net.minecraft.client.Minecraft;

/** Budget work against the player's cap and display. Ignore time spent in the limiter or a swap. */
public final class Governor {
    private static long budget = 16666667, cpu, gpu, slack;
    private static int refresh;
    private static volatile boolean busy;
    private Governor() {}

    private static long submitted;
    static void beforeInput() {
        if (!Feature.ANTI_LAG.on() || !Feature.GOVERNOR.on() || !gpuBound() || submitted == 0 || gpu >= 100000000L) return;
        // Keep a small safety margin for clock noise and late game ticks.
        long left = submitted + gpu - cpu - 550000L - System.nanoTime();
        if (left > 50000L) java.util.concurrent.locks.LockSupport.parkNanos(Math.min(8000000L, left));
    }

    static void update(long work) {
        if (!Feature.GOVERNOR.on()) { busy = false; return; }
        Minecraft mc = Minecraft.getMinecraft();
        if (refresh == 0 || (FrameTimeline.frameIndex() & 127) == 0) refresh = Goals.hz();
        int rate = mc.isFramerateLimitBelowMax() ? mc.getLimitFramerate() : refresh;
        if (mc.gameSettings.enableVsync) rate = Math.min(rate, refresh);
        budget = 1000000000L / Math.max(10, rate);
        if (work > 0 && work < 250000000L) cpu = cpu == 0 ? work : cpu + ((work - cpu) >> 3);
        gpu = (long) GpuTimer.gpuTime();
        submitted = System.nanoTime();
        slack = Math.max(0, budget - Math.max(cpu, gpu));
        busy = slack < budget / (busy ? 5 : 10);
    }

    public static boolean busy() { return Feature.GOVERNOR.on() && busy; }
    public static boolean gpuBound() { return gpu > cpu + 200000; }
    public static long slack() { return slack; }
    public static long cpu() { return cpu; }
    public static long gpu() { return gpu; }
    public static long uploads(long requested) { return busy() ? Math.max(262144, requested / 2) : requested; }
}
