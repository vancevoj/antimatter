package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Log;

import java.util.Arrays;

/**
 * Render thread frame intervals while the title screen is up and the background load still runs (from the "title"
 * mark to "loaded.full"): the measure for "background loading never starves the menus". Logged and in /antimatter boot.
 */
public final class MenuFrames {
    private static volatile boolean active;
    private static double[] ms = new double[4096];
    private static int n;
    private static long last;
    private static String result = "";

    private MenuFrames() {
    }

    static void mark(String name) {
        if (name.equals("title") && result.isEmpty()) {
            active = true;
        } else if (name.equals("loaded.full") && active) {
            active = false;
            report();
        }
    }

    /** From FrameTimeline at every present. */
    public static void onPresent(long now) {
        if (!active) {
            return;
        }
        synchronized (MenuFrames.class) {
            if (last != 0 && n < ms.length) {
                ms[n++] = (now - last) / 1e6;
            }
            last = now;
        }
    }

    private static synchronized void report() {
        if (n == 0) {
            result = "Menu frames during the background load: none (everything was loaded with the title)";
        } else {
            double[] a = Arrays.copyOf(ms, n);
            Arrays.sort(a);
            int over50 = 0;
            for (double v : a) {
                if (v > 50) {
                    over50++;
                }
            }
            result = String.format("Menu frames during the background load: %d frames, median %.1f ms, p95 %.1f ms, max %.1f ms, %d over 50 ms",
                    n, a[n / 2], a[Math.min(n - 1, (int) (n * 0.95))], a[n - 1], over50);
        }
        Log.info(result);
    }

    public static String line() {
        return result.isEmpty() ? "Menu frames during the background load: not measured yet" : result;
    }
}
