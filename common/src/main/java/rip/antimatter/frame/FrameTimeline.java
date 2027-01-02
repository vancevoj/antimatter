package rip.antimatter.frame;

import rip.antimatter.core.Feature;
import rip.antimatter.early.Reaching;
import rip.antimatter.hud.FpsOverlay;
import net.minecraft.client.Minecraft;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

/** A present interval is for the graph. Quality decisions instead use CPU work before swap and delayed GPU timing. */
public final class FrameTimeline {
    private static final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    private static long frame, start, cpuStart, cpu, previous, interval, toSwap;
    private static boolean measure;
    private static long submitted;
    public static long submitted() { return submitted; }
    private static final long[] history = new long[512];

    private FrameTimeline() {}
    public static long frameIndex() { return frame; }
    public static long lastInterval() { return interval; }
    public static long cpuTime() { return cpu; }
    public static long toSwap() { return toSwap; }

    private static long busy() {
        return threads.isCurrentThreadCpuTimeSupported() && threads.isThreadCpuTimeEnabled() ? threads.getCurrentThreadCpuTime() : -1;
    }

    public static void begin(Minecraft mc) {
        rip.antimatter.early.RivalsNotice.direct(mc);
        Retirement.limit();
        Governor.beforeInput();
        rip.antimatter.bench.Bench.tick(mc);
        frame++;
        boolean best = Reaching.on();
        boolean probe = Feature.PROBE.on();
        measure = Feature.GOVERNOR.on() || rip.antimatter.bench.Bench.measuring() || best || probe && (mc.gameSettings.showDebugInfo || FpsOverlay.active() == FpsOverlay.Mode.PERFORMANCE);
        rip.antimatter.probe.Forensics.watching(probe && Feature.FORENSICS.on() && mc.gameSettings.showDebugInfo);
        rip.antimatter.probe.Forensics.frameBegin(measure ? System.nanoTime() : 0);
        if (best) Reaching.tick(mc);
        if (!measure) return;
        if (Feature.GOVERNOR.on() || probe || best || rip.antimatter.bench.Bench.measuring()) GpuTimer.begin(frame);
        start = System.nanoTime();
        cpuStart = busy();
    }

    public static void submit() {
        rip.antimatter.probe.Forensics.frameEnd(0);
        if (!measure && FpsOverlay.active() == FpsOverlay.Mode.OFF && !Feature.DISTANT_LAND.on()) return;
        long now = System.nanoTime();
        submitted = now;
        if (measure) {
            GpuTimer.end(frame);
            toSwap = now - start;
            long duration = busy() - cpuStart;
            cpu = cpuStart >= 0 && duration > 0 ? duration : toSwap;
            Governor.update(cpu);
            if (Reaching.on()) Reaching.worked(now, cpu, toSwap);
        }
        interval = previous == 0 ? 0 : now - previous;
        previous = now;
        history[(int) (frame & (history.length - 1))] = interval;
        FpsOverlay.onFrame(now);
    }

    public static int low() {
        long[] copy = java.util.Arrays.stream(history).filter(v -> v > 0 && v < 1_000_000_000L).sorted().toArray();
        if (copy.length == 0) return 0;
        int n = (copy.length + 99) / 100;
        double sum = 0;
        for (int i = copy.length - n; i < copy.length; i++) sum += copy[i];
        return (int) Math.round(n * 1e9 / sum);
    }
}
