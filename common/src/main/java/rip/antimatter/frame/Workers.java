package rip.antimatter.frame;

import rip.antimatter.core.Feature;

/** Background construction yields to the render and integrated world threads. */
public final class Workers {
    private Workers() {}

    public static int processors(int count) {
        if (count <= 2) return count;
        if (Feature.LIMIT_WORKERS.on()) return Math.max(2, Math.min(count / 2, count - 2));
        if (Feature.BUILDERS.on() && count <= 8) return Math.max(2, count - 2);
        return count;
    }

    public static int land(int count) {
        if (!Feature.LIMIT_WORKERS.on()) return count;
        return Math.min(count, Governor.busy() ? 1 : 2);
    }

    public static void background(Thread worker) {
        if (!Feature.THREAD_HYGIENE.on()) return;
        try { worker.setPriority(Math.min(worker.getPriority(), Thread.NORM_PRIORITY - 2)); }
        catch (SecurityException restricted) { /* inherit the thread group's priority */ }
    }
}
