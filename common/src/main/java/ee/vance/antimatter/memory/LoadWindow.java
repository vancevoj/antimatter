package ee.vance.antimatter.memory;

import java.util.ArrayList;
import java.util.List;

/**
 * When the game makes its long-lived data: startup until everything is loaded, every resource and data pack reload,
 * and (for identifiers only) the first seconds after a world join, when registries, tags and recipes arrive.
 * Canonical tables live only while a window is open, so nothing accumulates and play costs nothing.
 */
public final class LoadWindow {
    private static int loading = 1; // open from JVM start
    private static int joining;
    private static volatile boolean loadingOpen = true, anyOpen = true;
    private static final List<Runnable> ON_LOADING_CLOSED = new ArrayList<>(), ON_ALL_CLOSED = new ArrayList<>();

    private LoadWindow() {
    }

    /** Startup or a reload is running. */
    public static boolean loading() {
        return loadingOpen;
    }

    /** Loading, or just after a world join. */
    public static boolean any() {
        return anyOpen;
    }

    public static synchronized void openLoading() {
        loading++;
        update();
    }

    public static synchronized void closeLoading() {
        if (loading > 0) {
            loading--;
        }
        update();
    }

    public static void openJoinFor(int seconds) {
        synchronized (LoadWindow.class) {
            joining++;
            update();
        }
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(seconds * 1000L);
            } catch (InterruptedException ignored) {
            }
            synchronized (LoadWindow.class) {
                joining--;
                update();
            }
        }, "Antimatter join window");
        t.setDaemon(true);
        t.start();
    }

    static synchronized void onLoadingClosed(Runnable r) {
        ON_LOADING_CLOSED.add(r);
    }

    static synchronized void onAllClosed(Runnable r) {
        ON_ALL_CLOSED.add(r);
    }

    private static void update() {
        boolean l = loading > 0, a = l || joining > 0;
        boolean loadingClosed = loadingOpen && !l, allClosed = anyOpen && !a;
        // Flags first: a table made after this point sees the window closed; one made before is dropped below.
        loadingOpen = l;
        anyOpen = a;
        if (loadingClosed) {
            ON_LOADING_CLOSED.forEach(Runnable::run);
        }
        if (allClosed) {
            ON_ALL_CLOSED.forEach(Runnable::run);
        }
    }
}
