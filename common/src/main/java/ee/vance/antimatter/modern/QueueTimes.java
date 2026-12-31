package ee.vance.antimatter.modern;

import com.mojang.renderpearl.api.device.GpuSurface;
import ee.vance.antimatter.probe.Watch;

import java.util.Arrays;
import java.util.Locale;

/** What handing a frame to the graphics card costs: the clock around the four queue calls. Keeps the numbers only while somebody looks. */
public final class QueueTimes {
    public static final int SUBMIT = 0, WAIT = 1, POLL = 2, PRESENT = 3, ACQUIRE = 4, JOIN = 5, SHOWN = 6, SHOWN_LANE = 7;
    private static final String[] NAMES = {"submit", "wait for the frame before", "is it done yet", "present", "next image", "waiting for the lane", "from reading the input to the present", "the same through the lane"};
    private static final int KEPT = 1 << 14;
    /** One writer per kind: the thread that makes the call. */
    private static final int[][] kept = new int[NAMES.length][];
    private static final long[] count = new long[NAMES.length], sum = new long[NAMES.length];
    private static volatile GpuSurface.PresentMode mode;

    private QueueTimes() {
    }

    /** A call is over that began at this time. */
    public static long end(int kind, long started) {
        long ns = System.nanoTime() - started;
        add(kind, ns);
        return ns;
    }

    static void add(int kind, long ns) {
        if (!Watch.on()) return;
        int[] k = kept[kind];
        if (k == null) k = kept[kind] = new int[KEPT];
        k[(int) (count[kind]++ & KEPT - 1)] = (int) Math.min(ns, Integer.MAX_VALUE);
        sum[kind] += ns;
    }

    private static long begun;
    private static volatile long sent;

    /** A frame begins on the thread that draws: the input is read from here on. */
    public static void begun() {
        begun = System.nanoTime();
    }

    /** The same for a frame whose input another thread read, at this time: called by the thread that draws, before it submits. */
    public static void begun(long at) {
        begun = at;
    }

    /** The frame is complete and goes to the queue. */
    public static void sent() {
        sent = begun;
    }

    /** It was handed to the screen. */
    public static void shown() {
        if (sent != 0) end(QueueLane.here() ? SHOWN_LANE : SHOWN, sent);
    }

    /** The surface was set up anew. */
    public static void mode(GpuSurface.PresentMode m) {
        mode = m;
    }

    public static void reset() {
        Arrays.fill(count, 0);
        Arrays.fill(sum, 0);
    }

    public static String stats() {
        StringBuilder s = new StringBuilder("Queue calls (").append(mode).append(')');
        long frames = Math.max(1, count[SUBMIT]);
        for (int i = 0; i < NAMES.length; i++) {
            int n = (int) Math.min(count[i], KEPT);
            if (n == 0) continue;
            int[] all = Arrays.copyOf(kept[i], n);
            Arrays.sort(all);
            s.append(String.format(Locale.ROOT, "%s %s %.1f us a frame (%.2f calls, half under %.1f, slowest 1%% from %.1f)", s.indexOf(":") < 0 ? ":" : ",", NAMES[i],
                    sum[i] / 1e3 / frames, count[i] / (double) frames, all[n / 2] / 1e3, all[(int) (n * 0.99)] / 1e3));
        }
        return s.toString();
    }
}
