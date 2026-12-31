package ee.vance.antimatter.plain;

/** Small things this version's Java does not have yet. Knows nothing of the game: the installer uses it too. */
public final class Old {
    private Old() {
    }

    /** Integral ceiling, including negative terrain heights. */
    public static int ceilDiv(int x, int y) {
        int q = x / y;
        return (x ^ y) >= 0 && x % y != 0 ? q + 1 : q;
    }

    public static int clamp(long v, int lo, int hi) { return (int) Math.min(hi, Math.max(v, lo)); }
    public static long clamp(long v, long lo, long hi) { return Math.min(hi, Math.max(v, lo)); }
    public static float clamp(float v, float lo, float hi) { return Math.min(hi, Math.max(v, lo)); }
    public static double clamp(double v, double lo, double hi) { return Math.min(hi, Math.max(v, lo)); }

    /** A colour given as four parts, with the game's own rounding, as one number. */
    public static int argb(float r, float g, float b, float a) {
        return ((int) (a * 255.0F) & 255) << 24 | ((int) (r * 255.0F) & 255) << 16 | ((int) (g * 255.0F) & 255) << 8 | (int) (b * 255.0F) & 255;
    }

    /** Work that mostly waits for the network, on a thread of its own. */
    public static Thread background(String name, Runnable work) {
        Thread t = new Thread(work, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    /** Changes a pool's size where Java can (19 and later) and returns the size it had. */
    public static int parallelism(java.util.concurrent.ForkJoinPool pool, int size) {
        int before = pool.getParallelism();
        try {
            java.util.concurrent.ForkJoinPool.class.getMethod("setParallelism", int.class).invoke(pool, size);
        } catch (ReflectiveOperationException olderJava) {
            // the pool keeps its size
        }
        return before;
    }

    /** What a finished task made, or null when it failed or was stopped. */
    public static <T> T made(java.util.concurrent.Future<T> f) {
        try {
            return f.isDone() && !f.isCancelled() ? f.get() : null;
        } catch (Exception failed) {
            return null;
        }
    }
}
