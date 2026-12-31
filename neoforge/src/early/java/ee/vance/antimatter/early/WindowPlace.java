package ee.vance.antimatter.early;

/** Sizes and places of a window that goes in and out of full screen. Everything is {x, y, width, height}. */
final class WindowPlace {
    private WindowPlace() {
    }

    /** The monitor that holds most of the window, as the game chooses it; the first one when none does, -1 without any. */
    static int monitor(int[] window, int[][] monitors) {
        int best = -1;
        long most = -1;
        for (int i = 0; i < monitors.length; i++) {
            long w = Math.max(0, Math.min(window[0] + window[2], monitors[i][0] + monitors[i][2]) - Math.max(window[0], monitors[i][0]));
            long h = Math.max(0, Math.min(window[1] + window[3], monitors[i][1] + monitors[i][3]) - Math.max(window[1], monitors[i][1]));
            if (w * h > most) {
                most = w * h;
                best = i;
            }
        }
        return best;
    }

    /**
     * Where the window goes when it leaves full screen on a monitor: the size and place it had. Without a usable size
     * (none, or as large as the monitor, which would look as if nothing had happened) two thirds of the monitor; without
     * a place on this monitor in the middle of it.
     */
    static int[] leaving(int[] kept, int[] monitor) {
        boolean size = kept != null && kept[2] > 0 && kept[3] > 0 && (kept[2] < monitor[2] || kept[3] < monitor[3]);
        int w = size ? kept[2] : Math.max(320, monitor[2] * 2 / 3), h = size ? kept[3] : Math.max(240, monitor[3] * 2 / 3);
        int x = size ? kept[0] : Integer.MIN_VALUE, y = size ? kept[1] : Integer.MIN_VALUE;
        long cx = (long) x + w / 2, cy = (long) y + h / 2;
        boolean here = cx >= monitor[0] && cx < monitor[0] + monitor[2] && cy >= monitor[1] && cy < monitor[1] + monitor[3];
        return here ? new int[]{x, y, w, h} : new int[]{monitor[0] + (monitor[2] - w) / 2, monitor[1] + (monitor[3] - h) / 2, w, h};
    }
}
