package rip.antimatter.early;

import java.util.*;

/** Small immutable collections and numeric operations used across the Java 8 clients. */
public final class Old {
    private Old() {}

    public static int ceilDiv(int x, int y) { return (int) -Math.floorDiv(-(long) x, (long) y); }

    public static Thread background(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    @SafeVarargs public static <T> List<T> list(T... values) {
        return Collections.unmodifiableList(Arrays.asList(values));
    }

    @SafeVarargs public static <T> Set<T> set(T... values) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(values)));
    }

    public static <T> List<T> copyList(Collection<? extends T> values) {
        return Collections.unmodifiableList(new ArrayList<T>(values));
    }

    public static <T> Set<T> copySet(Collection<? extends T> values) {
        return Collections.unmodifiableSet(new LinkedHashSet<T>(values));
    }

    public static int clamp(int x, int lo, int hi) { return Math.max(lo, Math.min(x, hi)); }
    public static int clamp(long x, int lo, int hi) { return (int) Math.max(lo, Math.min(x, hi)); }
    public static long clamp(long x, long lo, long hi) { return Math.max(lo, Math.min(x, hi)); }
    public static float clamp(float x, float lo, float hi) { return Math.max(lo, Math.min(x, hi)); }
    public static double clamp(double x, double lo, double hi) { return Math.max(lo, Math.min(x, hi)); }
}
